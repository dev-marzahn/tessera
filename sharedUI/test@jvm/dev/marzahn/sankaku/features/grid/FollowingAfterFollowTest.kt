package dev.marzahn.sankaku.features.grid

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.Feed
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.api.dto.TagDto
import dev.marzahn.sankaku.data.GridPlace
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.features.grid.TabLoadsFixture.Companion.FOLLOWED
import dev.marzahn.sankaku.features.grid.TabLoadsFixture.Companion.FOLLOWED_PAGES
import dev.marzahn.sankaku.features.grid.TabLoadsFixture.Companion.POSTS
import dev.marzahn.sankaku.features.grid.TabLoadsFixture.Companion.newestOf
import dev.marzahn.sankaku.queue.FeedMark
import dev.marzahn.sankaku.queue.FeedMarks
import dev.marzahn.sankaku.queue.FeedMarksStore
import dev.marzahn.sankaku.tabs.FollowingNewsSource
import dev.marzahn.sankaku.tabs.TabId
import dev.marzahn.sankaku.tabs.TabState
import org.koin.core.parameter.parametersOf
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class FollowingAfterFollowTest {
  private val app = TabLoadsFixture()
  private val following = listOf(Feed.Following.tag)
  private val rock = TagDto(name = "rock", tagName = "rock", id = "rock")

  @AfterTest
  fun stop() = app.stop()

  private fun grid(tags: List<String>, place: GridPlace? = null): GridViewModel =
    app.koin.koin.get { parametersOf(tags, place) }

  private fun GridViewModel.visit(): List<String> {
    val list = app.list(posts)
    app.show(shown)
    val ids = list.items.map { it.id }
    list.leave()
    app.hide(shown)
    return ids
  }

  private fun newInTheQueuePagesLine(): Int? {
    val feed = TabState(TabId("following"), listOf(Route.Grid(following)))
    return app.resultOf { app.koin.get<FollowingNewsSource>().load(feed) }.new
  }

  @Test
  fun aFirstPageLoadedWhileNothingWasFollowedIsNotWhatFollowingOpensWith() {
    app.start(signedIn = true)
    app.followNothing()
    app.preload(following)

    app.toggleFollow(rock)

    assertEquals(newestOf("rock"), grid(following).visit().first())
  }

  @Test
  fun aHiddenFollowingLoadsOnceWhenShownAfterAFollowAndAfterAnUnfollow() {
    app.start(signedIn = true)
    val grid = grid(following)
    assertFalse(newestOf("rock") in grid.visit())
    val contextBefore = grid.feedContext.value
    app.forgetAsked()

    app.toggleFollow(rock)
    assertEquals(listOf(FOLLOWED), app.askedPaths(), "hidden: the follow alone")
    app.forgetAsked()

    assertTrue(newestOf("rock") in grid.visit())
    assertEquals(1, app.asked(POSTS).count { it.cursor == null })
    assertEquals(FOLLOWED_PAGES, app.asked(FOLLOWED).size)
    assertNotEquals(contextBefore, grid.feedContext.value)
    app.forgetAsked()

    grid.visit()
    assertEquals(emptyList(), app.askedPaths(), "shown again with no follow since")

    app.toggleFollow(rock)
    assertFalse(newestOf("rock") in grid.visit())
  }

  @Test
  fun aFollowingOnScreenStaysAsItIsUntilYouComeBackToIt() {
    app.start(signedIn = true)
    val grid = grid(following)
    val list = app.list(grid.posts)
    app.show(grid.shown)
    val before = list.items
    app.forgetAsked()

    app.toggleFollow(rock)
    assertEquals(listOf(FOLLOWED), app.askedPaths())
    assertEquals(before, list.items)

    list.leave()
    app.hide(grid.shown)
    assertTrue(newestOf("rock") in grid.visit())
  }

  private fun GridViewModel.reload(list: ShownList<PostDto>) {
    app.resultOf {
      toTop()
      forgetPages()
    }
    list.refresh()
    app.settle()
  }

  private fun assertComingBackSendsNothing(grid: GridViewModel, list: ShownList<PostDto>) {
    val shown = list.items.map { it.id }
    app.forgetAsked()
    list.leave()
    app.hide(grid.shown)
    assertEquals(shown, grid.visit())
    assertEquals(emptyList(), app.askedPaths())
  }

  @Test
  fun aFollowingRefreshedOnScreenAfterAFollowSendsNothingWhenYouComeBackToIt() {
    app.start(signedIn = true)
    val grid = grid(following)
    val list = app.list(grid.posts)
    app.show(grid.shown)
    app.toggleFollow(rock)

    grid.reload(list)
    assertEquals(newestOf("rock"), list.items.first().id)
    assertComingBackSendsNothing(grid, list)

    app.toggleFollow(rock)
    assertFalse(newestOf("rock") in grid.visit())
  }

  @Test
  fun aFollowingLoadedAgainOnScreenByGOnlyAfterAFollowSendsNothingWhenYouComeBackToIt() {
    app.start(signedIn = true)
    val grid = grid(following)
    val list = app.list(grid.posts)
    app.show(grid.shown)
    app.toggleFollow(rock)

    app.koin.get<PrivacySettings>().setGOnly(true)
    app.settle()
    assertEquals(newestOf("rock"), list.items.first().id)
    assertComingBackSendsNothing(grid, list)
  }

  @Test
  fun aFollowingWhoseRefreshFailedAfterAFollowCatchesUpWhenYouComeBackToIt() {
    app.start(signedIn = true)
    val grid = grid(following)
    val list = app.list(grid.posts)
    app.show(grid.shown)
    app.toggleFollow(rock)

    app.offline = true
    grid.reload(list)
    app.offline = false
    list.leave()
    app.hide(grid.shown)

    assertEquals(newestOf("rock"), grid.visit().first())
  }

  @Test
  fun aFollowingRefreshedWhileTheFollowIsBeingSentReadsItsPostsAndTagsOnceSankakuTookIt() {
    app.start(signedIn = true)
    val grid = grid(following)
    val list = app.list(grid.posts)
    app.show(grid.shown)
    val contextBefore = grid.feedContext.value
    app.holdAnswers(FOLLOWED)
    app.toggleFollow(rock)

    grid.reload(list)
    app.answerHeld()

    assertEquals(newestOf("rock"), list.items.first().id)
    assertNotEquals(contextBefore, grid.feedContext.value)
    assertComingBackSendsNothing(grid, list)
  }

  @Test
  fun aFollowingWhosePlaceIsTriedAgainAfterAFollowReadsItsTagsWhenYouComeBackToIt() {
    app.start(signedIn = true)
    val grid = grid(following, GridPlace("never"))
    val list = app.list(grid.posts)
    app.show(grid.shown)
    assertEquals(PlaceLookup.GivenUp, grid.lookup.value)
    val contextBefore = grid.feedContext.value
    app.toggleFollow(rock)

    grid.retryPlace()
    app.settle()
    assertEquals(newestOf("rock"), list.items.first().id)
    list.leave()
    app.hide(grid.shown)
    grid.visit()

    assertNotEquals(contextBefore, grid.feedContext.value)
  }

  @Test
  fun aFollowingOpenedWhileTheFollowIsBeingSentShowsItOnceSankakuTookIt() {
    app.start(signedIn = true)
    val opened = grid(following)
    opened.visit()
    app.holdAnswers(FOLLOWED)
    app.toggleFollow(rock)
    app.forgetAsked()

    val list = app.list(opened.posts)
    app.show(opened.shown)
    app.answerHeld()

    assertTrue(newestOf("rock") in list.items.map { it.id })
    assertEquals(1, app.asked(POSTS).count { it.cursor == null })
  }

  @Test
  fun aFollowingOpenedMidwayStartsAtTheTopAfterAFollow() {
    app.start(signedIn = true)
    val grid = grid(following, GridPlace("on-page-2", cursor = "c2", page = 3))
    grid.visit()
    assertTrue(grid.midway.value)

    app.toggleFollow(rock)

    assertEquals(newestOf("rock"), grid.visit().first())
    assertFalse(grid.midway.value)
  }

  @Test
  fun theQueuePagesFollowingLineCountsWhatTheTagsFollowedNowMatch() {
    app.start(signedIn = true)
    app.koin.get<FeedMarksStore>().set(Feed.Following, FeedMarks(FeedMark("on-page-0", time = 0), at = 0))
    assertEquals(0, newInTheQueuePagesLine())

    app.toggleFollow(rock)
    assertEquals(1, newInTheQueuePagesLine())

    app.toggleFollow(rock)
    assertEquals(0, newInTheQueuePagesLine())
  }

  @Test
  fun aPageAskedForBeforeAFollowAndAnsweredAfterItIsNotWhatFollowingOpensWith() {
    app.start(signedIn = true)
    app.holdAnswers(POSTS)
    app.preload(following)
    app.toggleFollow(rock)
    app.answerHeld()

    assertEquals(newestOf("rock"), grid(following).visit().first())
  }

  @Test
  fun aPageAskedForBeforeAnOfflineFollowWasSentIsNotWhatFollowingOpensWith() {
    app.start(signedIn = true)
    app.offline = true
    app.toggleFollow(rock)
    app.offline = false
    app.holdAnswers(POSTS)
    app.preload(following)
    app.comeBackOnline()
    app.answerHeld()

    assertEquals(newestOf("rock"), grid(following).visit().first())
  }

  @Test
  fun aFollowSendsNothingForAFollowingOneSwipeAway() {
    app.start(signedIn = true)
    app.preload(following)
    app.forgetAsked()

    app.toggleFollow(rock)

    assertEquals(listOf(FOLLOWED), app.askedPaths())
  }

  @Test
  fun otherSearchesKeepTheirLoadedPagesAfterAFollow() {
    app.start(signedIn = true)
    val landscape = grid(listOf("landscape"))
    landscape.visit()
    app.toggleFollow(rock)
    app.forgetAsked()

    landscape.visit()
    grid(listOf("landscape")).visit()

    assertEquals(emptyList(), app.askedPaths())
  }
}
