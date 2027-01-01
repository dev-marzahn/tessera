package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.data.StartOn
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TestTimeSource

class StartEndsOffersTest {
  private val time = TestTimeSource()
  private val tabs = TabsController()
  private val navigator = TabsNavigator(tabs)
  private val privacy = PrivacySettings(InMemoryTextFile())
  private val deck = SortDeck(tabs, ClosedTabUndo(tabs))
  private val finds = BlockFinds(tabs, deck)
  private val upNext = noUpNext(tabs, privacy, deck)
  private val start = queueStart(tabs, privacy, time, deck = deck, upNext = upNext, finds = finds)

  private val artistX = Route.Grid(listOf("artist_x"))

  private fun comeBackAfterSixMinutes() {
    start.left()
    time += 6.minutes
    start.returned()
  }

  private fun sorting() {
    tabs.openSource("artist_a")
    tabs.openSource("artist_b")
    start.launched()
    start.closePage()
    deck.start()
    assertTrue(deck.running && deck.shown)
  }

  @Test
  fun aStartEndsTheSortDeckAndShowsTheQueuePage() {
    sorting()

    comeBackAfterSixMinutes()

    assertFalse(deck.running)
    assertFalse(deck.shown)
    assertNull(deck.card)
    assertTrue(start.pageOpen)
  }

  @Test
  fun aStartOnBrowseEndsTheSortDeckAndShowsBrowse() {
    sorting()
    privacy.setStartOn(StartOn.Browse)

    comeBackAfterSixMinutes()

    assertFalse(deck.running)
    assertFalse(start.pageOpen)
    assertEquals("Browse", tabs.activeTab.title)
  }

  @Test
  fun aStartEndsTheDeckWhileASourceIsGoneInto() {
    sorting()
    deck.goIn()
    assertNotNull(deck.goneIn)

    comeBackAfterSixMinutes()

    assertFalse(deck.running)
    assertNull(deck.goneIn)
    assertNull(upNext.sortGoneInto)
  }

  @Test
  fun aStartEndsTheBlockFindsOfferSoContinueShowsNone() {
    tabs.open(Route.Grid(listOf("landscape")), background = true)
    navigator.goTo(artistX)
    tabs.activeTab.markTouched(artistX)
    navigator.openInNewTab(Route.Grid(listOf("scenery")))
    start.launched()
    start.closePage()
    tabs.next()
    assertNotNull(finds.offer)

    comeBackAfterSixMinutes()
    start.closePage()

    assertNull(finds.offer)
  }
}
