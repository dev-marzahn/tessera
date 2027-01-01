package dev.marzahn.sankaku.features.grid

import dev.marzahn.sankaku.api.Feed
import dev.marzahn.sankaku.data.GridPlace
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.features.books.BookSeriesViewModel
import dev.marzahn.sankaku.features.books.SeriesState
import dev.marzahn.sankaku.features.grid.TabLoadsFixture.Companion.FOLLOWED
import dev.marzahn.sankaku.features.grid.TabLoadsFixture.Companion.FOLLOWED_PAGES
import dev.marzahn.sankaku.features.grid.TabLoadsFixture.Companion.POST
import dev.marzahn.sankaku.features.grid.TabLoadsFixture.Companion.POSTS
import dev.marzahn.sankaku.features.grid.TabLoadsFixture.Companion.SERIES
import dev.marzahn.sankaku.features.post.PostUiState
import dev.marzahn.sankaku.features.post.PostViewModel
import dev.marzahn.sankaku.queue.FeedGap
import dev.marzahn.sankaku.queue.FeedMark
import dev.marzahn.sankaku.queue.FeedMarks
import dev.marzahn.sankaku.queue.FeedMarksStore
import dev.marzahn.sankaku.queue.FeedReached
import dev.marzahn.sankaku.queue.TimeSpan
import org.koin.core.parameter.parametersOf
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Clock

class HiddenTabLoadsTest {
  private val app = TabLoadsFixture()

  @AfterTest
  fun stop() = app.stop()

  private fun grid(tags: List<String>, place: GridPlace? = null): GridViewModel =
    app.koin.koin.get { parametersOf(tags, place) }

  private fun following() = grid(listOf(Feed.Following.tag))

  private fun series(): BookSeriesViewModel = app.koin.koin.get { parametersOf("s1") }

  private fun post(): PostViewModel = app.koin.koin.get { parametersOf("p1") }

  private fun setGOnly(on: Boolean) {
    app.koin.get<PrivacySettings>().setGOnly(on)
    app.settle()
  }

  @Test
  fun followingReadsTheFollowedTagsOnceItIsShownAgain() {
    app.start(signedIn = true)
    val grid = following()
    app.show(grid.shown)
    val asSignedIn = grid.feedContext.value
    app.hide(grid.shown)
    app.forgetAsked()

    app.signOut()
    app.signIn()
    setGOnly(true)
    assertEquals(0, app.asked(FOLLOWED).size, "hidden")
    assertNull(grid.feedContext.value, "what the earlier search followed is forgotten")

    app.show(grid.shown)
    assertEquals(FOLLOWED_PAGES, app.asked(FOLLOWED).size, "shown again")
    assertNotEquals(asSignedIn, grid.feedContext.value)

    app.hide(grid.shown)
    app.show(grid.shown)
    assertEquals(FOLLOWED_PAGES, app.asked(FOLLOWED).size, "shown again with nothing changed")

    setGOnly(false)
    assertEquals(2 * FOLLOWED_PAGES, app.asked(FOLLOWED).size, "changed while shown")
  }

  @Test
  fun followingForgetsTheEarlierAccountsFollowedTagsWithGOnlyOnThroughout() {
    app.start(signedIn = true)
    setGOnly(true)
    val grid = following()
    app.show(grid.shown)
    assertNotEquals(null, grid.feedContext.value)
    app.hide(grid.shown)
    app.forgetAsked()

    app.signOut()
    app.signIn()
    assertNull(grid.feedContext.value)
    assertEquals(0, app.asked(FOLLOWED).size, "hidden")

    app.show(grid.shown)
    assertNotEquals(null, grid.feedContext.value)
  }

  @Test
  fun leavingFollowingStopsReadingTheFollowedTagsAndGoingBackFinishesIt() {
    app.start(signedIn = true)
    app.holdAnswers()
    val grid = following()
    app.show(grid.shown)
    app.hide(grid.shown)
    app.answerHeld()
    assertEquals(1, app.asked(FOLLOWED).size, "only the page already asked for")

    app.show(grid.shown)
    assertNotEquals(null, grid.feedContext.value)
  }

  @Test
  fun aPlaceSearchAfterASignInFindsLatePostsByTheNewAccountsFollowedTags() {
    app.start(signedIn = true)
    val earlier = following()
    app.show(earlier.shown)
    val readSignedIn = TimeSpan(from = 0, to = 0, read = 0, context = assertNotNull(earlier.feedContext.value))
    app.hide(earlier.shown)
    app.signOut()
    app.koin.get<FeedMarksStore>().set(
      Feed.Following,
      FeedMarks(FeedMark("on-page-0", time = 0), at = 0, reached = FeedReached(spans = listOf(readSignedIn))),
    )
    val grid = grid(listOf(Feed.Following.tag), GridPlace("gone"))
    app.show(grid.shown)
    assertEquals(PlaceLookup.GivenUp, grid.lookup.value, "no late posts signed out, so the place is searched for")
    app.hide(grid.shown)

    app.signIn()
    grid.retryPlace()
    app.show(grid.shown)
    assertNull(grid.lookup.value, "a late post opens the grid at the top")
  }

  @Test
  fun aGapJumpLooksForItsPlaceOnceFollowingIsShownAgain() {
    app.start(signedIn = true)
    val stop = FeedMark("on-page-2", time = 0, cursor = "c2", page = 3)
    val now = Clock.System.now().epochSeconds
    app.koin.get<FeedMarksStore>()
      .set(Feed.Following, FeedMarks(FeedMark("on-page-0", now), FeedGap(stop, until = stop, since = now), at = now))
    val grid = following()
    val left = app.list(grid.posts)
    app.show(grid.shown)
    grid.continueFromGap()
    app.settle()
    assertEquals("on-page-2", left.items.first().id)
    left.leave()
    app.hide(grid.shown)
    app.forgetAsked()

    setGOnly(true)
    app.signOut()
    assertEquals(0, app.asked(POSTS).size, "hidden")
    assertEquals(PlaceLookup.Looking, grid.lookup.value)

    app.show(grid.shown)
    val back = app.list(grid.posts)
    assertEquals(emptyList(), back.shownAtFirst, "nothing of the earlier account")
    assertEquals(listOf(false), app.asked(POSTS).filter { it.cursor == "c2" }.map { it.signedIn })
    assertEquals("on-page-2", back.items.first().id)

    app.hide(grid.shown)
    app.forgetAsked()
    app.show(grid.shown)
    assertEquals(0, app.asked(POSTS).size, "shown again with nothing changed")

    app.signIn()
    assertEquals(listOf(true), app.asked(POSTS).filter { it.cursor == "c2" }.map { it.signedIn }, "changed while shown")
  }

  @Test
  fun aBookSeriesLoadsOnceItIsShownAgain() {
    app.start(signedIn = true)
    val series = series()
    app.show(series.shown)
    assertIs<SeriesState.Loaded>(series.state.value)
    app.hide(series.shown)
    app.forgetAsked()

    setGOnly(true)
    app.signOut()
    assertEquals(0, app.asked(SERIES).size, "hidden")
    assertEquals(SeriesState.Loading, series.state.value, "nothing of the earlier account")

    app.show(series.shown)
    assertEquals(listOf(false), app.asked(SERIES).map { it.signedIn }, "shown again")
    assertIs<SeriesState.Loaded>(series.state.value)

    app.hide(series.shown)
    app.show(series.shown)
    assertEquals(1, app.asked(SERIES).size, "shown again with nothing changed")

    app.signIn()
    assertEquals(listOf(false, true), app.asked(SERIES).map { it.signedIn }, "changed while shown")
  }

  @Test
  fun aFailedPostLoadsOnceItIsShownAgain() {
    app.start(signedIn = true)
    app.postFails = true
    val post = post()
    app.show(post.shown)
    assertIs<PostUiState.Failed>(post.state.value)
    app.hide(post.shown)
    app.forgetAsked()

    app.signOut()
    app.signIn()
    app.signOut()
    assertEquals(0, app.asked(POST).size, "hidden")
    assertEquals(PostUiState.Loading, post.state.value, "nothing of the earlier account")

    app.show(post.shown)
    assertEquals(listOf(false), app.asked(POST).map { it.signedIn }, "shown again")
    assertIs<PostUiState.Failed>(post.state.value)

    app.hide(post.shown)
    app.show(post.shown)
    assertEquals(1, app.asked(POST).size, "shown again with nothing changed")

    app.postFails = false
    app.signIn()
    assertEquals(listOf(false, true), app.asked(POST).map { it.signedIn }, "changed while shown")
    assertIs<PostUiState.Loaded>(post.state.value)
  }

  @Test
  fun aPostAskedForByTheEarlierAccountIsNotShown() {
    app.start(signedIn = true)
    app.holdAnswers()
    val post = post()
    app.show(post.shown)
    app.hide(post.shown)
    app.signOut()
    app.answerHeld()
    assertEquals(PostUiState.Loading, post.state.value)

    app.show(post.shown)
    assertEquals(listOf(true, false), app.asked(POST).map { it.signedIn })
    assertIs<PostUiState.Loaded>(post.state.value)
  }

  @Test
  fun aPostStillLoadingWhileShownIsAskedForOnceMoreAfterASignOut() {
    app.start(signedIn = true)
    app.holdAnswers()
    val post = post()
    app.show(post.shown)
    app.signOut()
    assertEquals(PostUiState.Loading, post.state.value)

    app.answerHeld()
    assertEquals(listOf(true, false), app.asked(POST).map { it.signedIn })
    assertIs<PostUiState.Loaded>(post.state.value)
  }

  @Test
  fun leavingAGridStopsThePlaceSearchAndGoingBackFinishesIt() {
    app.start(signedIn = true)
    app.holdAnswers()
    val grid = grid(listOf("order:popularity"), GridPlace("on-page-4", cursor = "c1", page = 2))
    app.show(grid.shown)
    app.hide(grid.shown)
    app.answerHeld()
    assertEquals(listOf<String?>("c1"), app.asked(POSTS).map { it.cursor }, "only the page already asked for")

    app.show(grid.shown)
    assertEquals("on-page-4", assertIs<PlaceLookup.Found>(grid.lookup.value).post)
    assertEquals("on-page-4", app.list(grid.posts).items.first().id)
  }
}
