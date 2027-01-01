package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BlockOfferTest {
  private val tabs = TabsController()
  private val offer = BlockOffer()
  private val landscape = done("landscape")
  private val cat = done("cat")
  private val sailboat = done("sailboat")

  private fun done(tag: String): LeavingBlock.Done {
    tabs.open(Route.Grid(listOf(tag)), background = false)
    return LeavingBlock.Done(tabs.activeTab.id, tabs.activeTab.title, seen = 0)
  }

  private fun lineIsDue(isDue: Boolean, on: LeavingBlock.Done = sailboat) = offer.holdBack(isDue, shownBlock = on.head)

  @Test
  fun anOfferMadeWhileALineIsDueShowsOnceThereIsNone() {
    lineIsDue(true)
    offer.show(landscape)
    assertNull(offer.pending)
    assertNull(offer.title)
    assertEquals(emptySet(), offer.offered)

    lineIsDue(false)
    assertEquals(landscape.head, offer.pending)
    assertEquals(setOf(landscape.head), offer.offered)
  }

  @Test
  fun anOfferAlreadyUpGoesWhenALineComesAndStaysAway() {
    offer.show(landscape)
    lineIsDue(true)
    lineIsDue(false)
    assertNull(offer.pending)
    assertEquals(setOf(landscape.head), offer.offered)
  }

  @Test
  fun aNewerOfferReplacesTheOneThatWaits() {
    lineIsDue(true)
    offer.show(landscape)
    offer.show(cat)
    lineIsDue(false)
    assertEquals(cat.head, offer.pending)
    assertEquals(setOf(cat.head), offer.offered)
  }

  @Test
  fun anOfferThatWaitsGoesWithItsSource() {
    lineIsDue(true)
    offer.show(landscape)
    offer.endUnlessOpen(tabs.tabs.value)
    assertEquals(landscape.head, offer.shownOrWaiting)

    tabs.close(landscape.head)
    offer.endUnlessOpen(tabs.tabs.value)
    lineIsDue(false)
    assertNull(offer.pending)
  }

  @Test
  fun anOfferThatWaitsNeverShowsOnItsOwnSourceAndCanBeMadeAgain() {
    lineIsDue(true)
    offer.show(landscape)
    lineIsDue(false, on = landscape)
    assertNull(offer.shownOrWaiting)
    assertEquals(emptySet(), offer.offered)
  }
}
