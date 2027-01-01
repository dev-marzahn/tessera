package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import kotlin.test.Test
import kotlin.test.assertEquals

class OpenedForLaterTest {
  private val tabs = TabsController()

  private fun titles() = tabs.tabs.value.map { it.title }

  private fun tab(title: String) = tabs.tabs.value.single { it.title == title }

  private fun later(tag: String) = tabs.open(Route.Grid(listOf(tag)), background = true)

  private fun queueOfThree() {
    tabs.openSource("artist_a")
    tabs.openSource("artist_b")
    tabs.openSource("artist_c")
    assertEquals(listOf("Browse", "Artist A", "Artist B", "Artist C"), titles())
  }

  @Test
  fun twoSearchesOpenedForLaterStandRightAfterTheCurrentBlockInOpeningOrder() {
    queueOfThree()
    tabs.activate(tab("Artist A").id)
    tabs.keep("k1")

    later("artist_l1")
    later("artist_l2")

    assertEquals(listOf("Browse", "Artist A", "k1", "Artist L1", "Artist L2", "Artist B", "Artist C"), titles())
    assertEquals("Artist A", tabs.activeTab.title)
  }

  @Test
  fun aSearchOpenedForLaterFromAKeptPostGoesAfterItsWholeBlock() {
    queueOfThree()
    tabs.activate(tab("Artist A").id)
    tabs.keep("k1", "k2")
    tabs.activate(tab("k1").id)

    later("artist_l1")

    assertEquals(listOf("Browse", "Artist A", "k1", "k2", "Artist L1", "Artist B", "Artist C"), titles())
  }

  @Test
  fun whatTheOpenedForLaterOpenedInTurnStaysAheadOfTheNextOneFromTheCurrentBlock() {
    queueOfThree()
    tabs.activate(tab("Artist A").id)
    later("artist_l1")
    tabs.activate(tab("Artist L1").id)
    later("artist_l3")
    tabs.activate(tab("Artist A").id)

    later("artist_l2")

    assertEquals(listOf("Browse", "Artist A", "Artist L1", "Artist L3", "Artist L2", "Artist B", "Artist C"), titles())
  }

  @Test
  fun whatAClosedSearchForLaterOpenedInTurnStillCountsAsTheCurrentBlocks() {
    queueOfThree()
    tabs.activate(tab("Artist A").id)
    later("artist_l1")
    tabs.activate(tab("Artist L1").id)
    later("artist_l3")
    tabs.close(tab("Artist L1").id)
    tabs.activate(tab("Artist A").id)

    later("artist_l2")

    assertEquals(listOf("Browse", "Artist A", "Artist L3", "Artist L2", "Artist B", "Artist C"), titles())
  }

  @Test
  fun anotherBlocksSearchesForLaterAreNotSkipped() {
    queueOfThree()
    tabs.activate(tab("Artist B").id)
    later("artist_l1")
    tabs.activate(tab("Artist A").id)

    later("artist_l2")

    assertEquals(listOf("Browse", "Artist A", "Artist L2", "Artist B", "Artist L1", "Artist C"), titles())
  }
}
