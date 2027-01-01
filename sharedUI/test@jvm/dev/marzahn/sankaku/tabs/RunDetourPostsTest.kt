package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.queue.SeenStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class RunDetourPostsTest {
  private fun inEachRun(
    before: RunFixture.() -> Unit = {},
    check: RunFixture.() -> Unit,
  ) = KeptRunKind.entries.forEach { kind ->
    with(RunFixture()) {
      before()
      start(kind)
      check()
      assertEquals(kind, tabs.keptRunKind())
    }
  }

  private fun RunFixture.search(tag: String): TabState {
    navigator.goTo(Route.Grid(listOf(tag)))
    return tabs.activeTab
  }

  private fun RunFixture.openLone(id: String) = navigator.goTo(keptPost(id))

  private fun RunFixture.keep(vararg ids: String): List<TabState> {
    tabs.keep(*ids)
    return ids.map { id -> tabs.tabs.value.first { it.postId == id } }
  }

  private fun RunFixture.assertMoves(forward: Boolean, vararg through: TabState) = through.forEach { item ->
    assertSame(item, tabs.neighbour(forward))
    assertTrue(if (forward) noUpNext(tabs).forward() else tabs.previous())
    assertSame(item, tabs.activeTab)
  }

  private fun RunFixture.assertBackShows(vararg through: TabState) = through.forEach { item ->
    navigator.goBack()
    assertSame(item, tabs.activeTab)
  }

  private fun RunFixture.assertPlace(place: String) =
    assertEquals(place, runPillText(KeptRunKind.Kept, checkNotNull(tabs.runProgress())).figures)

  private fun RunFixture.dropShown() = ClosedTabUndo(tabs).dragClose(tabs.active.value, noUpNext(tabs))

  private fun RunFixture.undoDrop(): TabState {
    ClosedTabUndo(tabs).undo(tabs.closed.value.last(), Closing.Closed)
    return tabs.activeTab
  }

  private val TabState.postId: String? get() = (top as? Route.Post)?.id

  @Test
  fun postsKeptIntoASearchAreShownBeforeItsRunPost() = inEachRun {
    search("tag")
    val (first, second) = keep("first", "second")
    assertMoves(forward = true, first, second, posts[0])
    assertPlace("1 of 3")
    assertMoves(forward = true, posts[1])
    assertPlace("2 of 3")
  }

  @Test
  fun aRunPostsSourceShowsOnlyWhatWasKeptDuringTheRun() = inEachRun(before = { tabs.keepInto(source, "old") }) {
    tabs.jumpTo(source.id)
    val (first, second) = keep("first", "second")
    assertMoves(forward = true, first, second, posts[0], posts[1])
  }

  @Test
  fun aSourceGoneThroughReturnsStraightToTheItemItWasOpenedFrom() = inEachRun {
    val search = search("tag")
    val (kept) = keep("kept")
    assertMoves(forward = true, kept, posts[0])
    tabs.jumpTo(search.id)
    assertMoves(forward = true, posts[0], posts[1])
  }

  @Test
  fun movingBackShowsEachKeptPostThenTheSourceThenTheRunPost() = inEachRun {
    val search = search("tag")
    val (first, second) = keep("first", "second")
    assertMoves(forward = true, first, second)
    assertMoves(forward = false, first, search, posts[0])
  }

  @Test
  fun aSearchOpenedFromAKeptPostReturnsToThatPostFirst() = inEachRun {
    search("tag")
    val (first, second) = keep("first", "second")
    assertMoves(forward = true, first)
    search("inner")
    val (inner) = keep("inner post")
    assertMoves(forward = true, inner, first, second, posts[0])
  }

  @Test
  fun aPostOpenedFromAKeptPostReturnsToIt() = inEachRun {
    search("tag")
    val (first, second) = keep("first", "second")
    for (opener in listOf(first, second)) {
      assertMoves(forward = true, opener)
      openLone("on from ${opener.postId}")
      assertMoves(forward = true, opener)
      openLone("closed from ${opener.postId}")
      dropShown()
      assertSame(opener, tabs.activeTab)
      undoDrop()
      assertMoves(forward = true, opener)
      openLone("back from ${opener.postId}")
      assertMoves(forward = false, opener)
      tabs.close(tabs.tabs.value.first { it.postId == "back from ${opener.postId}" }.id)
    }
    assertMoves(forward = true, posts[0])
  }

  @Test
  fun aKeptPostOpenedFromAnotherReturnsToIt() = inEachRun {
    search("tag")
    val (first, second) = keep("first", "second")
    assertMoves(forward = true, first)
    openLone("second")
    assertSame(second, tabs.activeTab)
    assertMoves(forward = true, first, posts[0])
  }

  @Test
  fun aPostWhoseOpenerWasDroppedGoesOnWithTheDetour() = inEachRun {
    val search = search("tag")
    val (first, second) = keep("first", "second")
    assertMoves(forward = true, first)
    openLone("opened")
    tabs.close(first.id)
    assertSame(search, tabs.neighbour(forward = false))
    assertMoves(forward = true, second, posts[0])
  }

  @Test
  fun movingBackFromASearchWhoseOpenerWasDroppedReturnsToTheOuterSource() = inEachRun {
    val search = search("tag")
    val (first, second) = keep("first", "second")
    assertMoves(forward = true, first, second)
    search("inner")
    tabs.close(second.id)
    assertMoves(forward = false, search, posts[0])
  }

  @Test
  fun aDroppedPostLandsOnTheNextAndUndoBringsItBackInItsPlace() = inEachRun {
    val search = search("tag")
    val (first, second) = keep("first", "second")
    assertMoves(forward = true, first)

    dropShown()
    assertSame(second, tabs.activeTab)
    val firstBack = undoDrop()
    assertEquals("first", firstBack.postId)
    assertMoves(forward = false, search)
    assertMoves(forward = true, firstBack, second)

    dropShown()
    assertSame(posts[0], tabs.activeTab)
    assertPlace("1 of 3")
    assertNull(tabs.backReturnOf(posts[0]))
    val secondBack = undoDrop()
    assertEquals("second", secondBack.postId)
    assertMoves(forward = false, firstBack)
    assertMoves(forward = true, secondBack, posts[0])
  }

  @Test
  fun closingTheSourceLandsOnItsFirstUnseenPostWhichStillLeadsBackToTheRun() = inEachRun {
    val search = search("tag")
    val (first, second) = keep("first", "second")
    tabs.close(search.id)
    assertSame(first, tabs.activeTab)
    assertMoves(forward = true, second)
    assertMoves(forward = false, first, posts[0])
  }

  @Test
  fun closingTheRunPostFromItsDetourLeadsOnToTheNextRunPost() = inEachRun {
    search("tag")
    val (kept) = keep("kept")
    tabs.close(posts[0].id)
    assertMoves(forward = true, kept, posts[1], posts[2])
  }

  @Test
  fun aPostSeenSinceItWasKeptIsPassedOver() {
    val seen = SeenStore(InMemoryTextFile())
    with(RunFixture(TabsController(history = QueueHistory(seen)))) {
      start(KeptRunKind.Unseen)
      search("tag")
      val (first, second) = keep("first", "second")
      seen.record("first", "mfirst")
      assertMoves(forward = true, second)
      assertMoves(forward = false, first)
    }
  }

  @Test
  fun aDetourFromTheLastRunPostEndsOnTheEndCard() = inEachRun {
    assertMoves(forward = true, posts[1], posts[2])
    search("tag")
    val (kept) = keep("kept")
    assertMoves(forward = true, kept, posts[2])
    assertPlace("3 of 3")
    val upNext = noUpNext(tabs)
    upNext.forward()
    assertEquals(UpNextCard.KeptEnd, upNext.card)
  }

  @Test
  fun backRetracesEachStepOfTheDetour() = inEachRun {
    val search = search("tag")
    val (first, second) = keep("first", "second")
    assertMoves(forward = true, first, second)
    assertMoves(forward = false, first, search)
    assertBackShows(first, second, first, search, posts[0])
  }

  @Test
  fun aSearchOpenedFromARunPostReachedAheadOfItsTurnLeavesTheRunsPlace() = inEachRun {
    navigator.goTo(keptPost("p2"))
    search("tag")
    val (kept) = keep("kept")
    assertMoves(forward = true, kept, posts[2], posts[0])
    assertPlace("1 of 3")
  }

  @Test
  fun aClosedSourceSearchedAgainFurtherInStillLeadsBackToTheRun() = inEachRun {
    val search = search("tag")
    val (first, second) = keep("first", "second")
    tabs.close(search.id)
    assertSame(first, tabs.activeTab)
    search("inner")
    val (inner) = keep("inner post")
    assertMoves(forward = true, inner)
    search("tag")
    assertMoves(forward = true, second, inner, first, posts[0])
  }

  @Test
  fun noFindsAreOfferedOnTheWayBackIntoTheRun() = inEachRun {
    val finds = BlockFinds(tabs, SortDeck(tabs, ClosedTabUndo(tabs)))
    search("tag")
    val (first) = keep("first")
    assertMoves(forward = true, first)
    search("inner")
    tabs.openSource("found")
    assertMoves(forward = true, first, posts[0])
    assertNull(finds.offer)
  }
}
