package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ReturnPathTest {
  private var tabs = TabsController()
  private var undo = ClosedTabUndo(tabs)
  private var deck = SortDeck(tabs, undo)
  private var upNext = noUpNext(tabs, deck = deck)
  private var navigator = TabsNavigator(tabs)

  private fun TabState.scrolled() = markTouched(top as Route.Grid)

  private fun moveOn() {
    upNext.forward()
    deck.itemShown(tabs.active.value)
  }

  private fun closeActive() {
    undo.dragClose(tabs.active.value, upNext)
    deck.itemShown(tabs.active.value)
  }

  private fun openTag(tag: String): TabState {
    navigator.goTo(Route.Grid(listOf(tag)))
    deck.itemShown(tabs.active.value)
    return tabs.activeTab
  }

  private fun openPost(id: String, fromTag: String): TabState {
    tabs.openLone(Route.Post(id, "m$id", listOf(fromTag), label = id))
    deck.itemShown(tabs.active.value)
    return tabs.activeTab
  }

  private data class Chain(
    val s: TabState,
    val k: TabState,
    val a: TabState,
    val a1: TabState,
    val b: TabState,
    val b1: TabState,
    val c: TabState,
  )

  private fun buildThreeDeepChainUnderSort(): Chain {
    tabs.openSource("artist_root", shown = true).scrolled()
    tabs.open(Route.Grid(listOf("source_s")), background = true)
    deck.start()
    deck.goIn()
    val s = tabs.activeTab.also { it.scrolled() }
    tabs.keep("k")
    val k = tabs.tabs.value.single { it.title == "k" }
    tabs.activate(k.id)
    deck.itemShown(k.id)

    val a = openTag("tag_a").also { it.scrolled() }
    val a1 = openPost("a1", "tag_a")
    val b = openTag("tag_b").also { it.scrolled() }
    val b1 = openPost("b1", "tag_b")
    val c = openTag("tag_c")
    return Chain(s, k, a, a1, b, b1, c)
  }

  private fun remainingDeckTitles(): List<String> {
    val titles = mutableListOf<String>()
    while (deck.card != null) {
      titles += deck.card!!.title
      deck.later()
    }
    return titles
  }

  @Test
  fun threeDeepChainUnwindsForwardAndSortWaitsThenNextRunOffersOnlyUntouchedSources() {
    val chain = buildThreeDeepChainUnderSort()

    assertNotEquals(Ahead.Sort, upNext.ahead())
    moveOn()
    assertEquals(chain.b1.id, tabs.active.value)
    assertFalse(deck.shown)

    assertNotEquals(Ahead.Sort, upNext.ahead())
    moveOn()
    assertEquals(chain.a1.id, tabs.active.value)
    assertFalse(deck.shown)

    assertNotEquals(Ahead.Sort, upNext.ahead())
    moveOn()
    assertEquals(chain.k.id, tabs.active.value)
    assertFalse(deck.shown)
    assertEquals(chain.s.id, deck.goneIn)

    assertEquals(Ahead.Sort, upNext.ahead())
    moveOn()
    assertTrue(deck.shown)
    assertEquals("Source S", deck.card?.title)

    assertTrue(isNewSource(chain.c))
    assertFalse(isNewSource(chain.b))
    assertFalse(isNewSource(chain.a))

    deck.start()
    assertTrue(deck.running)
    assertEquals(listOf("Tag C"), remainingDeckTitles())
    val openTitles = tabs.tabs.value.map { it.title }
    assertTrue("Tag B" in openTitles)
    assertTrue("Tag A" in openTitles)
  }

  @Test
  fun threeDeepChainUnwindsByClosingEachSourcesLastItemAndTouchedSourcesStayOutOfSort() {
    val chain = buildThreeDeepChainUnderSort()

    assertNotEquals(Ahead.Sort, upNext.ahead())
    closeActive()
    assertEquals(chain.b1.id, tabs.active.value)
    assertFalse(deck.shown)

    assertNotEquals(Ahead.Sort, upNext.ahead())
    closeActive()
    assertEquals(chain.a1.id, tabs.active.value)
    assertFalse(deck.shown)

    assertNotEquals(Ahead.Sort, upNext.ahead())
    closeActive()
    assertEquals(chain.k.id, tabs.active.value)
    assertFalse(deck.shown)
    assertEquals(chain.s.id, deck.goneIn)

    assertEquals(Ahead.Sort, upNext.ahead())
    moveOn()
    assertTrue(deck.shown)
    assertEquals("Source S", deck.card?.title)

    deck.start()
    assertFalse(deck.running)
    val openTitles = tabs.tabs.value.map { it.title }
    assertFalse("Tag C" in openTitles)
    assertTrue("Tag B" in openTitles)
    assertTrue("Tag A" in openTitles)
  }

  private fun relaunchFromSaved() {
    val saved = tabs.saved()
    tabs = TabsController(RecordingTabStateStore(saved))
    undo = ClosedTabUndo(tabs)
    deck = SortDeck(tabs, undo)
    upNext = noUpNext(tabs, deck = deck)
    navigator = TabsNavigator(tabs)
  }

  @Test
  fun threeDeepChainHoldsAcrossRelaunchAndNextSortOffersOnlyUntouchedSources() {
    val chain = buildThreeDeepChainUnderSort()
    relaunchFromSaved()

    assertEquals(chain.c.id, tabs.active.value)
    assertNotEquals(Ahead.Sort, upNext.ahead())
    moveOn()
    assertEquals(chain.b1.id, tabs.active.value)
    assertFalse(deck.shown)

    assertNotEquals(Ahead.Sort, upNext.ahead())
    moveOn()
    assertEquals(chain.a1.id, tabs.active.value)
    assertFalse(deck.shown)

    assertNotEquals(Ahead.Sort, upNext.ahead())
    moveOn()
    assertEquals(chain.k.id, tabs.active.value)
    assertFalse(deck.shown)

    deck.start()
    assertTrue(deck.running)
    assertEquals(listOf("Tag C"), remainingDeckTitles())
    val openTitles = tabs.tabs.value.map { it.title }
    assertTrue("Tag B" in openTitles)
    assertTrue("Tag A" in openTitles)
  }

  @Test
  fun threeDeepChainHoldsAcrossRelaunchWhenClosingEachSourcesLastItem() {
    val chain = buildThreeDeepChainUnderSort()
    relaunchFromSaved()

    assertEquals(chain.c.id, tabs.active.value)
    assertNotEquals(Ahead.Sort, upNext.ahead())
    closeActive()
    assertEquals(chain.b1.id, tabs.active.value)
    assertFalse(deck.shown)

    assertNotEquals(Ahead.Sort, upNext.ahead())
    closeActive()
    assertEquals(chain.a1.id, tabs.active.value)
    assertFalse(deck.shown)

    assertNotEquals(Ahead.Sort, upNext.ahead())
    closeActive()
    assertEquals(chain.k.id, tabs.active.value)
    assertFalse(deck.shown)

    deck.start()
    assertFalse(deck.running)
    val openTitles = tabs.tabs.value.map { it.title }
    assertFalse("Tag C" in openTitles)
    assertTrue("Tag B" in openTitles)
    assertTrue("Tag A" in openTitles)
  }

  @Test
  fun jumpingBackToAnEarlierSourceOnThePathDoesNotLoopAndStillUnwindsToKeptPost() {
    val chain = buildThreeDeepChainUnderSort()

    moveOn()
    assertEquals(chain.b1.id, tabs.active.value)

    val jumped = openTag("tag_a")
    assertEquals(chain.a.id, jumped.id)
    assertFalse(deck.shown)
    assertNotEquals(Ahead.Sort, upNext.ahead())

    moveOn()
    assertEquals(chain.a1.id, tabs.active.value)
    assertFalse(deck.shown)
    assertNotEquals(Ahead.Sort, upNext.ahead())

    moveOn()
    assertEquals(chain.k.id, tabs.active.value)
    assertFalse(deck.shown)
    assertEquals(chain.s.id, deck.goneIn)
  }

  @Test
  fun tappingAnAlreadyOpenSourceAfterTheGoneInSourceDoesNotKickBackToSort() {
    tabs.openSource("artist_root", shown = true).scrolled()
    tabs.open(Route.Grid(listOf("source_s")), background = true)
    tabs.open(Route.Grid(listOf("tag_after")), background = true)
    deck.start()
    deck.goIn()
    val s = tabs.activeTab.also { it.scrolled() }
    tabs.keep("k")
    val k = tabs.tabs.value.single { it.title == "k" }
    tabs.activate(k.id)
    deck.itemShown(k.id)

    val after = openTag("tag_after")
    assertEquals(after.id, tabs.active.value)
    assertFalse(deck.shown)
    assertEquals(s.id, deck.goneIn)
    assertNotEquals(Ahead.Sort, upNext.ahead())

    moveOn()
    assertEquals(k.id, tabs.active.value)
    assertFalse(deck.shown)
  }

  @Test
  fun closingAnIntermediatePostOnThePathStillUnwindsToTheEarlierPost() {
    val chain = buildThreeDeepChainUnderSort()

    tabs.close(chain.b1.id)
    moveOn()

    assertEquals(chain.a1.id, tabs.active.value)
    assertFalse(deck.shown)
    moveOn()
    assertEquals(chain.k.id, tabs.active.value)
  }

  @Test
  fun closingSourceSToKeptPostsStillUnwindsChainAndNextSortOffersOnlyUntouchedSources() {
    tabs.openSource("artist_root", shown = true).scrolled()
    tabs.open(Route.Grid(listOf("source_s")), background = true)
    deck.start()
    deck.goIn()
    tabs.activeTab.scrolled()
    tabs.keep("k")
    deck.closeAndNext()
    val k = tabs.activeTab
    assertTrue(deck.inKept)

    openTag("tag_a").scrolled()
    openPost("a1", "tag_a")
    openTag("tag_b").scrolled()
    openPost("b1", "tag_b")
    openTag("tag_c")

    moveOn()
    assertEquals("b1", tabs.activeTab.title)
    assertFalse(deck.shown)
    moveOn()
    assertEquals("a1", tabs.activeTab.title)
    assertFalse(deck.shown)
    moveOn()
    assertEquals(k.id, tabs.active.value)
    assertFalse(deck.shown)

    assertEquals(Ahead.Sort, upNext.ahead())
    moveOn()
    assertTrue(deck.shown)
    assertTrue(deck.stopped)

    deck.start()
    assertTrue(deck.running)
    assertEquals(listOf("Tag C"), remainingDeckTitles())
  }
}
