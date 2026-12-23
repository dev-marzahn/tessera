package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BlockProgressTest {
  private val tabs = TabsController()
  private val seen = mutableSetOf<String>()
  private val isSeen: (TabState) -> Boolean = { it.kind.isKept && it.title in seen }

  private fun post(id: String) = Route.Post(id, md5 = null, originTags = emptyList(), label = id, rating = "s")

  private fun keep(id: String, from: String) = tabs.openInBlock(listOf(Route.Grid(listOf(from), at = id), post(id)))

  private fun id(title: String) = tabs.tabs.value.single { it.title == title }.id

  private fun progress(title: String) = blockProgress(tabs.tabs.value, id(title), isSeen)

  private fun queue() {
    tabs.open(Route.Grid(listOf("landscape")), background = false)
    keep("l1", "landscape")
    keep("l2", "landscape")
    keep("l3", "landscape")
    tabs.open(Route.Grid(listOf("cat")), background = false)
    keep("c1", "cat")
  }

  @Test
  fun aKeptItemSaysItsPlaceInItsBlockAndItsHeadWhatsLeft() {
    queue()
    seen += "l1"
    assertEquals(
      BlockProgress("Landscape", position = 2, kept = 3, left = 2, closed = false, feed = false),
      progress("l2"),
    )
    assertEquals("2 / 3 · from Landscape", blockChipText(progress("l2")!!))
    assertEquals("Landscape · 2 left", blockChipText(progress("Landscape")!!))
    assertEquals("Kept item 2 of 3 from Landscape, 2 left", blockChipSpoken(progress("l2")!!))
    seen += listOf("l2", "l3")
    assertEquals("Landscape · all seen", blockChipText(progress("Landscape")!!))
    assertNull(progress("Browse"))
  }

  @Test
  fun withoutTheSeenHistoryItSaysOnlyWhatsKept() {
    queue()
    val source = blockProgress(tabs.tabs.value, id("Landscape"), seen = null)!!
    val kept = blockProgress(tabs.tabs.value, id("l2"), seen = null)!!

    assertEquals("Landscape · 3 kept", blockChipText(source))
    assertEquals("Landscape, 3 kept", blockChipSpoken(source))
    assertEquals("2 / 3 · from Landscape", blockChipText(kept))
    assertEquals("Kept item 2 of 3 from Landscape", blockChipSpoken(kept))
  }

  @Test
  fun aClosedSourcesKeptPostsAreABlockOfTheirOwn() {
    queue()
    tabs.close(id("Landscape"))
    val p = progress("l3")!!
    assertEquals("3 / 3 · from Landscape (closed)", blockChipText(p))
    assertEquals(true, p.closed)
  }

  @Test
  fun whatsLeftOfTheQueueCountsUnseenKeptItemsOnly() {
    queue()
    assertEquals(4, keptLeft(tabs.tabs.value, isSeen))
    seen += listOf("l1", "c1")
    assertEquals(2, keptLeft(tabs.tabs.value, isSeen))
  }

  private fun leaving(
    left: TabId?,
    now: TabId,
    hadKept: Boolean = true,
    offered: Set<TabId> = emptySet(),
    unviewed: Pair<Boolean, Boolean> = true to true,
  ): LeavingBlock {
    val index = tabs.queueIndex()
    return leavingBlockFor(
      Moved(index, left, hadKept, unviewed.first, unviewed.second, index.contiguousBlockOf(now)?.head, isSeen),
      offered,
    )
  }

  @Test
  fun leavingASourceWhoseKeptItemsWereAllSeenOffersToCloseIt() {
    queue()
    seen += listOf("l1", "l2", "l3")
    val landscape = id("Landscape")
    val said = leaving(landscape, now = id("Cat"))
    assertEquals(LeavingBlock.Done(landscape, "Landscape", seen = 3), said)
    assertEquals(LeavingBlock.None, leaving(landscape, now = id("Cat"), offered = setOf(landscape)))
    seen -= "l3"
    assertEquals(LeavingBlock.None, leaving(landscape, now = id("Cat")))
    assertEquals(LeavingBlock.None, leaving(landscape, now = id("l3")))
  }

  @Test
  fun usingUpTheLastKeptItemSaysTheQueueIsDone() {
    queue()
    seen += listOf("l1", "l2", "l3", "c1")
    val said = leaving(id("Cat"), now = id("Browse"), unviewed = true to false)
    assertEquals(LeavingBlock.QueueDone, said)
    assertEquals(
      LeavingBlock.None,
      leaving(
        id("Browse"),
        now = id("Landscape"),
        hadKept = false,
        offered = setOf(id("Cat")),
        unviewed = false to false,
      ),
    )
  }

  @Test
  fun aFeedIsNeverOffered() {
    tabs.open(Route.Grid(listOf("feed:following")), background = false)
    keep("f1", "feed:following")
    tabs.open(Route.Grid(listOf("cat")), background = false)
    keep("c1", "cat")
    seen += "f1"
    val said = leaving(id("Following"), now = id("Cat"))
    assertEquals(LeavingBlock.None, said)
  }

  @Test
  fun aClosedSourcesBlockClosesWhole() {
    queue()
    tabs.close(id("Landscape"))
    val (batch, title) = tabs.closeBlock(id("l2"))!!
    assertEquals("Landscape (closed)", title)
    assertEquals(3, batch.size)
    assertEquals(listOf("Browse", "Cat", "c1"), tabs.tabs.value.map { it.title })
  }

  @Test
  fun theStripUnderlinesBlocksWithKeptItems() {
    queue()
    val strip = stripBlocks(tabs.tabs.value)
    assertEquals(listOf(false, true, true, true, true, true, true), strip.map { it.underlined })
    assertEquals(listOf(0, 0, 0, 0, 0, 1, 1), strip.map { it.block })
    assertEquals(listOf(false, true, true, true, false, true, false), strip.map { it.joinsNext })
    assertEquals(listOf(false, true, false, false, false, true, false), strip.map { it.startsBlock })
  }

  @Test
  fun theListsSelectionStopsAtItsEnds() {
    val a = TabId("a")
    val b = TabId("b")
    assertEquals(b, queueListStep(listOf(a, b), a, down = true))
    assertNull(queueListStep(listOf(a, b), b, down = true))
    assertNull(queueListStep(listOf(a, b), a, down = false))
  }
}
