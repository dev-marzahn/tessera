package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Clock

internal class RunFixture(val tabs: TabsController = TabsController()) {
  val navigator = TabsNavigator(tabs)
  val source = tabs.openSource("artist")
  val posts = List(3) { tabs.keepInto(source, "p$it") }
  val ids = posts.map { it.id }

  fun start(kind: KeptRunKind) {
    when (kind) {
      KeptRunKind.Kept -> tabs.startKeptRun(ids, ids.first())
      KeptRunKind.Unseen -> tabs.startUnseenRun(ids)
      KeptRunKind.Later -> {
        posts.forEach { it.markLater() }
        tabs.startLaterRun(ids)
      }
    }
  }
}

class RunDetourTest {
  private fun checkReturn(open: RunFixture.() -> Unit) {
    for (kind in KeptRunKind.entries) {
      for (at in 0..1) with(RunFixture()) {
        start(kind)
        repeat(at) { assertTrue(tabs.next()) }
        open()
        assertNull(tabs.runProgress())
        assertSame(posts[at], tabs.neighbour(forward = true))
        assertTrue(noUpNext(tabs).forward())
        assertSame(posts[at], tabs.activeTab)
        assertEquals(kind, tabs.keptRunKind())
        assertEquals("${at + 1} of 3", runPillText(kind, checkNotNull(tabs.runProgress())).figures)
        assertTrue(tabs.next())
        assertSame(posts[at + 1], tabs.activeTab)
      }
    }
  }

  @Test
  fun movingOnFromATagSearchReturnsToItsRunPost() = checkReturn {
    navigator.goTo(Route.Grid(listOf("tag")))
  }

  @Test
  fun movingOnFromTheSourceJumpReturnsToItsRunPost() = checkReturn {
    tabs.jumpTo(source.id)
  }

  @Test
  fun movingOnFromARecommendationReturnsToItsRunPost() = checkReturn {
    navigator.goTo(keptPost("recommended"))
  }

  @Test
  fun aRecommendationAlreadyInTheRunReturnsToItsOpener() = checkReturn {
    navigator.goTo(keptPost("p2"))
    assertSame(posts.last(), tabs.activeTab)
  }

  @Test
  fun backFromARestoredRunPostToAnOutsideOpenerEndsTheRun() = with(RunFixture()) {
    tabs.activate(ids.first())
    navigator.goTo(keptPost("recommended"))
    val recommended = tabs.active.value
    tabs.startKeptRun(listOf(recommended, ids.last()), recommended)
    val closed = checkNotNull(tabs.close(recommended))
    ClosedTabUndo(tabs).undo(closed, Closing.Closed)
    assertEquals(1, tabs.runProgress()?.place)
    tabs.closeBack(tabs.active.value)
    assertSame(posts.first(), tabs.activeTab)
    assertTrue(tabs.next())
    assertSame(posts[1], tabs.activeTab)
  }

  @Test
  fun aMissingCurrentPostFallsBackInReverseAtTheEndOfTheRun() = with(RunFixture()) {
    val run = KeptRun(KeptRunKind.Kept, ids, ids.last(), Clock.System.now())
    val queue = RunQueue(posts, viewed = TabState::later)
    val withoutLast = RunQueue(posts, gone = setOf(ids.last()), viewed = TabState::later)
    assertNull(run.landing(queue, ids.last(), forward = true))
    assertSame(posts[1], run.landing(withoutLast, source.id, forward = true))
  }

  @Test
  fun closingTheCurrentPostPrefersTheNextSurvivor() = with(RunFixture()) {
    val run = KeptRun(KeptRunKind.Kept, ids, ids[1], Clock.System.now())
    val withoutCurrent = RunQueue(posts, gone = setOf(ids[1]), viewed = TabState::later)
    assertSame(posts.last(), run.landing(withoutCurrent, ids[1], forward = true))
  }

  @Test
  fun closingTheCurrentPostFromOneFurtherOnShowsThePostsBetween() = with(RunFixture()) {
    tabs.startKeptRun(ids, ids.first())
    navigator.goTo(keptPost("p2"))
    tabs.close(ids.first())
    assertSame(posts[1], tabs.neighbour(forward = true))
    assertTrue(tabs.next())
    assertSame(posts[1], tabs.activeTab)
    assertTrue(tabs.next())
    assertSame(posts[2], tabs.activeTab)
  }

  @Test
  fun closingTheCurrentPostFromTheNextOneMovesPastIt() = with(RunFixture()) {
    tabs.startKeptRun(ids, ids.first())
    navigator.goTo(keptPost("p1"))
    tabs.close(ids.first())
    assertTrue(tabs.next())
    assertSame(posts[2], tabs.activeTab)
  }

  @Test
  fun openingRecentlyClosedLeavesTheRunAndFollowsQueueOrder() = with(RunFixture()) {
    val unrelated = tabs.openSource("unrelated", shown = true)
    val next = tabs.openSource("next")
    val closed = checkNotNull(tabs.close(unrelated.id))
    tabs.startKeptRun(ids, ids.first())
    ClosedTabUndo(tabs).reopen(closed)
    assertEquals(unrelated.top, tabs.activeTab.top)
    assertSame(next, tabs.tabs.value[tabs.tabs.value.indexOf(tabs.activeTab) + 1])
    assertTrue(tabs.next())
    assertSame(next, tabs.activeTab)
  }

  @Test
  fun backFromANestedRecommendationReturnsToItsImmediateOpener() = with(RunFixture()) {
    tabs.startKeptRun(ids, ids.first())
    navigator.goTo(keptPost("outer"))
    val outer = tabs.activeTab
    navigator.goTo(keptPost("inner"))
    tabs.closeBack(tabs.active.value)
    assertSame(outer, tabs.activeTab)
    assertTrue(tabs.next())
    assertSame(posts.first(), tabs.activeTab)
  }

  @Test
  fun closingARecommendationAndUndoingItPreservesTheReturn() = with(RunFixture()) {
    tabs.startKeptRun(ids, ids.first())
    navigator.goTo(keptPost("recommended"))
    tabs.close(tabs.activeTab.id)
    assertSame(posts.first(), tabs.activeTab)
    ClosedTabUndo(tabs).undo(tabs.closed.value.first(), Closing.Closed)
    assertTrue(tabs.next())
    assertSame(posts.first(), tabs.activeTab)
  }

  @Test
  fun closingTheLastRunPostWhileOnItsSourceRestoresQueueMoves() = with(RunFixture()) {
    tabs.startKeptRun(ids.take(1), ids.first())
    tabs.jumpTo(source.id)
    tabs.close(ids.first())
    assertTrue(tabs.next())
    assertSame(posts[1], tabs.activeTab)
  }

  @Test
  fun closingAllRunPostsWhileOnTheirSourceRestoresQueueMoves() = with(RunFixture()) {
    tabs.startKeptRun(ids.take(2), ids.first())
    tabs.jumpTo(source.id)
    tabs.closeAll(ids.take(2))
    assertTrue(tabs.next())
    assertSame(posts.last(), tabs.activeTab)
  }

  @Test
  fun closingTheJumpedToBlockReturnsToTheNextSurvivingRunPost() = with(RunFixture()) {
    val other = tabs.keepInto(tabs.openSource("other"), "last")
    tabs.openSource("unrelated")
    tabs.startKeptRun(ids + other.id, ids[1])
    tabs.jumpTo(source.id)
    tabs.closeAll(ids + source.id)
    assertSame(other, tabs.activeTab)
    assertEquals(4, tabs.runProgress()?.place)
  }

  @Test
  fun droppingTheOnlyPostInTheQueueStillShowsTheKeptEnd() = with(RunFixture()) {
    tabs.close(source.id)
    tabs.closeAll(tabs.tabs.value.map { it.id } - ids.first())
    tabs.startKeptRun(ids.take(1), ids.first())
    val upNext = noUpNext(tabs)
    ClosedTabUndo(tabs).dragClose(ids.first(), upNext)
    assertEquals(UpNextCard.KeptEnd, upNext.card)
    assertEquals(Route.Grid(emptyList()), tabs.activeTab.top)
  }

  @Test
  fun aRunStartedWhileInsideSortDoesNotReturnToTheDeck() = with(RunFixture()) {
    val deck = SortDeck(tabs, ClosedTabUndo(tabs))
    val upNext = noUpNext(tabs, deck = deck)
    deck.startFinds(listOf(source), next = null, then = null)
    deck.goIn()
    assertEquals(source.id, deck.goneIn)
    tabs.startKeptRun(ids, ids.last())
    deck.itemShown(tabs.active.value)
    upNext.forward()
    assertEquals(UpNextCard.KeptEnd, upNext.card)
    assertSame(posts.last(), tabs.activeTab)
  }

  @Test
  fun returningFromASearchDoesNotInterruptTheRunWithSortFinds() = with(RunFixture()) {
    val finds = BlockFinds(tabs, SortDeck(tabs, ClosedTabUndo(tabs)))
    tabs.startKeptRun(ids, ids.first())
    navigator.goTo(Route.Grid(listOf("tag")))
    tabs.openSource("found")
    assertTrue(tabs.next())
    assertSame(posts.first(), tabs.activeTab)
    assertNull(finds.offer)
  }
}
