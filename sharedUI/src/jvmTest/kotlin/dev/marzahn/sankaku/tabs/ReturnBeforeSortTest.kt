package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReturnBeforeSortTest {
  private val tabs = TabsController()
  private val undo = ClosedTabUndo(tabs)
  private val deck = SortDeck(tabs, undo)
  private val upNext = noUpNext(tabs, deck = deck)

  private fun TabState.scrolled() = markTouched(top as Route.Grid)

  private fun shown(): String = tabs.activeTab.title

  private fun moveOn() {
    upNext.forward()
    deck.itemShown()
  }

  private fun goneIntoSortFromASourceWithSearchesForLater(): TabState {
    tabs.openSource("artist_s", shown = true).scrolled()
    tabs.open(Route.Grid(listOf("artist_l1")), background = true)
    tabs.open(Route.Grid(listOf("artist_l2")), background = true)
    deck.start()
    deck.goIn()
    return tabs.activeTab.also { it.scrolled() }
  }

  private fun openNow(tag: String): TabState {
    tabs.search(Route.Grid(listOf(tag)))
    deck.itemShown()
    return tabs.activeTab
  }

  @Test
  fun finishingASourceOpenedNowFromTheSourceGoneIntoLandsBackOnItNotOnSort() {
    val goneInto = goneIntoSortFromASourceWithSearchesForLater()
    assertEquals("Artist L1", goneInto.title)
    openNow("artist_n").scrolled()

    moveOn()

    assertEquals("Artist L1", shown())
    assertFalse(deck.shown)
    assertEquals(goneInto.id, deck.goneIn)
  }

  private fun tagTappedOnTheShownPost(): TabState {
    deck.itemShown()
    TabsNavigator(tabs).goTo(Route.Grid(listOf("artist_n")))
    deck.itemShown()
    return tabs.activeTab.also { it.scrolled() }
  }

  @Test
  fun finishingASearchOpenedFromATagOnAPostOpenedFromTheSourceGoneIntoLandsBackOnThatPostNotOnSort() {
    val goneInto = goneIntoSortFromASourceWithSearchesForLater()
    tabs.openLone(Route.Post("p1", "m1", listOf("artist_l1"), label = "p1"))
    val post = tabs.activeTab

    tagTappedOnTheShownPost()
    moveOn()

    assertEquals(post.id, tabs.active.value)
    assertFalse(deck.shown)
    assertEquals(goneInto.id, deck.goneIn)
  }

  @Test
  fun closingASearchOpenedFromATagOnAKeptPostOfTheSourceGoneIntoLandsBackOnThatPostNotOnSort() {
    val goneInto = goneIntoSortFromASourceWithSearchesForLater()
    tabs.keep("k1")
    val kept = tabs.tabs.value.single { it.title == "k1" }
    tabs.activate(kept.id)

    val opened = tagTappedOnTheShownPost()
    undo.dragClose(opened.id, upNext)
    deck.itemShown()

    assertEquals(kept.id, tabs.active.value)
    assertFalse(deck.shown)
    assertEquals(goneInto.id, deck.goneIn)
  }

  @Test
  fun finishingItsKeptPostsLandsBackOnTheSourceGoneIntoNotOnSort() {
    goneIntoSortFromASourceWithSearchesForLater()
    openNow("artist_n").scrolled()
    tabs.keep("k1", "k2")
    tabs.activate(tabs.tabs.value.single { it.title == "k2" }.id)
    deck.itemShown()

    moveOn()

    assertEquals("Artist L1", shown())
    assertFalse(deck.shown)
  }

  @Test
  fun closingTheSourceOpenedNowLandsBackOnTheSourceGoneIntoNotOnSort() {
    goneIntoSortFromASourceWithSearchesForLater()
    val opened = openNow("artist_n")
    opened.scrolled()

    undo.dragClose(opened.id, upNext)
    deck.itemShown()

    assertEquals("Artist L1", shown())
    assertFalse(deck.shown)
  }

  @Test
  fun sortComesBackOnlyOnceTheSourceGoneIntosOwnBlockIsFinished() {
    goneIntoSortFromASourceWithSearchesForLater()
    openNow("artist_n").scrolled()
    moveOn()
    tabs.keep("k1")
    tabs.activate(tabs.tabs.value.single { it.title == "k1" }.id)
    deck.itemShown()
    assertFalse(deck.shown)

    assertEquals(Ahead.Sort, upNext.ahead())
    moveOn()

    assertTrue(deck.shown)
  }
}
