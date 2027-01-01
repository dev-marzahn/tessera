package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.queue.SourceKey
import dev.marzahn.sankaku.testing.TestClock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

class TabsQueueTest {
  private val clock = TestClock()
  private val tabs = TabsController(clock = clock)
  private val navigator = TabsNavigator(tabs)
  private val artist = Route.Grid(listOf("artist_x"))
  private val byPopularity = Route.Grid(listOf("order:popularity", "artist_x"))

  private fun tabOf(route: Route) = tabs.tabs.value.single { it.top == route }

  @Test
  fun aGridIsASourceAFeedIsAFeedAndAPostIsAKeptPost() {
    assertEquals(QueueKind.Source, queueKind(artist))
    assertEquals(QueueKind.Source, queueKind(Route.Grid(emptyList())))
    assertEquals(QueueKind.Feed, queueKind(Route.Grid(listOf("feed:following"))))
    assertEquals(QueueKind.Feed, queueKind(Route.Grid(listOf("feed:for-you", "rating:s"))))
    assertEquals(QueueKind.KeptPost, queueKind(Route.Post("p1", null, emptyList())))
  }

  @Test
  fun aScreenThatIsNeitherIsOther() {
    assertEquals(QueueKind.Other, queueKind(null))
  }

  @Test
  fun theKindFollowsNavigation() {
    val tab = tabs.activeTab
    assertEquals(QueueKind.Source, tab.kind)

    tab.backStack.add(Route.Post("p1", "m1", emptyList()))
    assertEquals(QueueKind.KeptPost, tab.kind)

    tab.backStack.removeAt(tab.backStack.lastIndex)
    assertEquals(QueueKind.Source, tab.kind)

    navigator.goTo(Route.Grid(listOf("feed:following")))
    assertEquals(QueueKind.Feed, tabs.activeTab.kind)
  }

  @Test
  fun openingTheSameTagsInAnotherOrderGoesToTheOpenSource() {
    tabs.open(byPopularity, background = true)
    val source = tabOf(byPopularity)
    val count = tabs.tabs.value.size

    navigator.goTo(artist)

    assertEquals(count, tabs.tabs.value.size)
    assertEquals(source.id, tabs.active.value)
    assertEquals(listOf<Route>(byPopularity), source.backStack.toList())
  }

  @Test
  fun aRatingVariantIsTheSameSource() {
    tabs.open(artist, background = true)
    val count = tabs.tabs.value.size

    tabs.open(Route.Grid(listOf("-rating:e", "artist_x")), background = false)
    tabs.open(Route.Grid(listOf("rating:s", "artist_x")), background = true)

    assertEquals(count, tabs.tabs.value.size)
    assertEquals(tabOf(artist).id, tabs.active.value)
  }

  @Test
  fun aBackgroundOpenOfAnOpenSourceAddsNothingAndSaysWhere() {
    tabs.open(byPopularity, background = true)

    val position = navigator.openInNewTab(artist)

    assertEquals(tabs.tabs.value.indexOf(tabOf(byPopularity)) + 1, position)
    assertEquals(2, tabs.tabs.value.size)
    assertEquals(QueueKind.Source, tabs.activeTab.kind)
    assertEquals(listOf<Route>(Route.Grid(emptyList())), tabs.activeTab.backStack.toList())
  }

  @Test
  fun differentContentTagsMakeANewSource() {
    tabs.open(artist, background = true)

    tabs.open(Route.Grid(listOf("artist_x", "blue_hair")), background = true)
    tabs.open(Route.Grid(listOf("artist_y")), background = true)

    assertEquals(4, tabs.tabs.value.size)
  }

  @Test
  fun aNewOrderSearchedOnTheSourceShownRunsInIt() {
    navigator.goTo(artist)
    val tab = tabs.activeTab

    navigator.goToTyped(byPopularity)

    assertEquals(1, tabs.tabs.value.size)
    assertEquals(byPopularity, tab.top)
  }

  @Test
  fun aSourceIsFoundByItsKey() {
    tabs.open(byPopularity, background = true)

    assertSame(tabOf(byPopularity), tabs.sourceFor(SourceKey.of(listOf("ARTIST_X"))!!))
    assertNull(tabs.sourceFor(SourceKey.of(listOf("artist_y"))!!))
  }

  @Test
  fun aFeedStillOpensBesideASourceWithTheSameKey() {
    val followingByPopularity = Route.Grid(listOf("feed:following", "order:popularity"))
    tabs.open(followingByPopularity, background = true)

    tabs.open(Route.Grid(listOf("feed:following")), background = true)

    assertEquals(3, tabs.tabs.value.size)
  }

  @Test
  fun openingFollowingTwiceGivesOneItem() {
    val following = Route.Grid(listOf("feed:following"))
    tabs.open(following, background = true)
    val count = tabs.tabs.value.size

    assertSame(tabOf(following), tabs.open(following, background = true))
    assertSame(tabOf(following), tabs.open(following, background = false))
    assertEquals(count, tabs.tabs.value.size)
    assertEquals(tabOf(following).id, tabs.active.value)

    tabs.activate(tabs.tabs.value.first { it.top != following }.id)
    navigator.goTo(following)
    assertEquals(count, tabs.tabs.value.size)
    assertEquals(tabOf(following).id, tabs.active.value)
    assertEquals(
      listOf<Route>(Route.Grid(emptyList())),
      tabs.tabs.value.first { it.top != following }.backStack.toList(),
    )
  }

  @Test
  fun aFeedWithARatingFilterIsTheSameFeed() {
    tabs.open(Route.Grid(listOf("feed:for-you")), background = true)
    val count = tabs.tabs.value.size

    tabs.open(Route.Grid(listOf("feed:for-you", "rating:s")), background = true)

    assertEquals(count, tabs.tabs.value.size)
  }

  @Test
  fun followingAndForYouAreTwoItems() {
    tabs.open(Route.Grid(listOf("feed:following")), background = true)
    val count = tabs.tabs.value.size

    tabs.open(Route.Grid(listOf("feed:for-you")), background = true)

    assertEquals(count + 1, tabs.tabs.value.size)
  }

  @Test
  fun browsePopularAndTopNeverMerge() {
    tabs.open(Route.Grid(listOf("order:popularity")), background = true)
    tabs.open(Route.Grid(listOf("order:quality")), background = true)
    tabs.open(Route.Grid(emptyList()), background = true)

    assertEquals(4, tabs.tabs.value.size)
  }

  @Test
  fun aKeptPostsSourceIsItsBlockHead() {
    navigator.goTo(artist)
    val source = tabs.activeTab
    navigator.openInNewTab(Route.Post("p1", "m1", artist.tags))
    val kept = tabs.tabs.value.single { it.kind == QueueKind.KeptPost }

    assertSame(source, tabs.sourceOf(kept))
    assertNull(tabs.sourceOf(source))
  }

  @Test
  fun aPostOnItsOwnHasNoSource() {
    tabs.open(Route.Post("p1", "m1", emptyList()), background = true)

    assertNull(tabs.sourceOf(tabs.tabs.value.single { it.kind == QueueKind.KeptPost }))
  }

  @Test
  fun showingOrScrollingATabTouchesIt() {
    tabs.open(artist, background = true)
    val tab = tabOf(artist)
    val opened = clock.now

    clock.advanceBy(5.minutes)
    assertEquals(opened, tab.touched)
    tabs.activate(tab.id)
    assertEquals(clock.now, tab.touched)

    clock.advanceBy(5.minutes)
    tabs.touch(tab.id)
    assertEquals(clock.now, tab.touched)
  }

  @Test
  fun keepingAPostAgainResetsItsKeptAt() {
    navigator.goTo(artist)
    val post = Route.Post("p1", "m1", artist.tags)
    navigator.openInNewTab(post)
    val kept = tabs.tabs.value.single { it.top == post }
    val first = clock.now
    assertEquals(first, kept.keptAt)

    clock.advanceBy(10.minutes)
    assertEquals(tabs.tabs.value.indexOf(kept) + 1, navigator.openInNewTab(post))

    assertEquals(clock.now, kept.keptAt)
  }

  @Test
  fun keepingASeenKeptPostAgainMakesItUnseenAgain() {
    val seen = SeenStore(InMemoryTextFile(), clock)
    navigator.goTo(artist)
    val post = Route.Post("p1", "m1", artist.tags)
    navigator.openInNewTab(post)
    val kept = tabs.tabs.value.single { it.top == post }
    assertFalse(kept.seenSinceKept(seen))
    assertFalse(tabs.keptPostSeen("p1", seen))

    clock.advanceBy(10.minutes)
    seen.record("p1", "m1")
    assertTrue(kept.seenSinceKept(seen))
    assertTrue(tabs.keptPostSeen("p1", seen))

    clock.advanceBy(1.minutes)
    val wasSeen = tabs.keptPostSeen("p1", seen)
    navigator.openInNewTab(post)

    assertTrue(wasSeen)
    assertFalse(kept.seenSinceKept(seen))
    assertFalse(tabs.keptPostSeen("p1", seen))
    assertTrue(seen.isSeen("p1", "m1"))
  }

  @Test
  fun markUnseenMakesASeenKeptPostUnseenAndAnExactCopyToo() {
    val seen = SeenStore(InMemoryTextFile(), clock)
    navigator.goTo(artist)
    val post = Route.Post("p1", "m1", artist.tags)
    navigator.openInNewTab(post)
    val kept = tabs.tabs.value.single { it.top == post }
    clock.advanceBy(10.minutes)
    seen.record("p2", "m1")
    assertTrue(kept.seenSinceKept(seen))

    clock.advanceBy(1.minutes)
    tabs.keepAgain(kept.id)

    assertFalse(kept.seenSinceKept(seen))
    assertFalse(tabs.activeTab.seenSinceKept(seen))
  }

  @Test
  fun aPostOpenedInATabIsKeptFromThen() {
    val tab = tabs.activeTab
    assertNull(tab.keptAt)

    clock.advanceBy(1.minutes)
    tab.backStack.add(Route.Post("p1", "m1", emptyList()))
    tabs.touch(tab.id)

    assertEquals(clock.now, tab.keptAt)
  }

  @Test
  fun aLonePostIsKeptFromItsSource() {
    navigator.goTo(artist)
    val source = tabs.activeTab
    clock.advanceBy(1.minutes)

    navigator.goTo(Route.Post("p1", "m1", artist.tags))

    val lone = tabs.activeTab
    assertEquals(QueueKind.KeptPost, lone.kind)
    assertEquals(clock.now, lone.keptAt)
    assertSame(source, tabs.sourceOf(lone))
    assertNull(source.keptAt)
  }

  @Test
  fun aReopenedPostKeepsItsKeptAtAndSession() {
    navigator.goTo(artist)
    navigator.openInNewTab(Route.Post("p1", "m1", artist.tags))
    val kept = tabs.tabs.value.single { it.kind == QueueKind.KeptPost }
    val keptAt = kept.keptAt

    tabs.close(kept.id)
    clock.advanceBy(1.minutes)
    tabs.reopenClosed()

    val back = tabs.tabs.value.single { it.kind == QueueKind.KeptPost }
    assertEquals(keptAt, back.keptAt)
    assertEquals(kept.addedIn, back.addedIn)
  }
}
