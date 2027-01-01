package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.InMemoryTextFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClosedSourceBlockTest {
  private val file = InMemoryTextFile(null)
  private val store = FileTabStateStore(file)
  private val tabs = TabsController(store)
  private val artist = Route.Grid(listOf("artist_x"))

  private fun post(id: String) = Route.Post(id, md5 = null, originTags = emptyList(), label = id)

  private fun keep(id: String) = tabs.openInBlock(listOf(Route.Grid(listOf("artist_x"), at = id), post(id)))

  private fun titles() = tabs.tabs.value.map { it.title }

  private fun tab(title: String) = tabs.tabs.value.single { it.title == title }

  private fun twoBlocks() {
    tabs.open(artist, background = false)
    keep("p1")
    keep("p2")
    tabs.open(Route.Grid(listOf("other")), background = false)
    tabs.openInBlock(listOf(post("p3")))
    assertEquals(listOf("Browse", "Artist X", "p1", "p2", "Other", "p3"), titles())
  }

  @Test
  fun closingASourceLeavesItsKeptPostsMarkedAsAClosedBlock() {
    twoBlocks()
    val head = tab("Artist X")

    val closed = tabs.close(head.id)

    assertNotNull(closed)
    assertEquals(2, closed.keptStay)
    assertEquals("Closed “Artist X” · 2 kept stay", Closing.Closed.words(closed).spoken)
    assertEquals(listOf("Browse", "p1", "p2", "Other", "p3"), titles())
    assertEquals(listOf("artist_x"), tab("p1").closedSource)
    assertEquals(listOf("artist_x"), tab("p2").closedSource)
    assertNull(tab("p3").closedSource)
    assertEquals(head.id, tab("p1").head)
    assertEquals("from Artist X (closed)", closedBlockTitle(tab("p1").closedSource!!))
  }

  @Test
  fun aSourceWithNoKeptPostsClosesAsBefore() {
    tabs.open(artist, background = false)

    val closed = tabs.close(tabs.activeTab.id)

    assertNotNull(closed)
    assertEquals(0, closed.keptStay)
    assertEquals("Closed “Artist X”", Closing.Closed.words(closed).spoken)
  }

  @Test
  fun theCloseLabelSaysHowManyKeptPostsStay() {
    twoBlocks()

    assertEquals("Close Artist X · 2 kept stay", closeLabel(tab("Artist X"), tabs.keptPostsOf(tab("Artist X"))))
    assertEquals("Close", closeLabel(tab("Other"), 0))
    assertEquals("Close", closeLabel(tab("p1"), 0))
  }

  @Test
  fun undoBringsTheSourceBackInFrontOfItsKeptPosts() {
    twoBlocks()
    val closed = tabs.close(tab("Artist X").id)!!

    tabs.reopen(closed)

    assertEquals(listOf("Browse", "Artist X", "p1", "p2", "Other", "p3"), titles())
    assertEquals(tab("Artist X").id, tab("p1").block)
    assertNull(tab("p1").closedSource)
    assertNull(tab("p2").closedSource)
  }

  @Test
  fun holdingXToReopenDoesTheSame() {
    twoBlocks()
    tabs.close(tab("Artist X").id)

    tabs.reopenClosed()

    assertEquals(listOf("Browse", "Artist X", "p1", "p2", "Other", "p3"), titles())
    assertNull(tab("p1").closedSource)
  }

  @Test
  fun recentlyClosedKeepsTheEntryAndReopensIt() {
    twoBlocks()
    val closed = tabs.close(tab("Artist X").id)!!

    assertEquals(listOf(closed), tabs.closed.value)
    tabs.reopen(tabs.closed.value.single())

    assertEquals(tab("Artist X").id, tab("p2").block)
  }

  @Test
  fun aSourceOpenedLaterOnTheSameSearchTakesTheBlockToTheLaterPlace() {
    twoBlocks()
    tabs.close(tab("Artist X").id)

    tabs.open(Route.Grid(listOf("order:popularity", "artist_x")), background = true)

    val head = tabs.tabs.value[3]
    assertEquals(Route.Grid(listOf("order:popularity", "artist_x")), head.top)
    assertEquals(listOf("Browse", "Other", "p3"), titles().take(3))
    assertEquals(listOf("p1", "p2"), titles().drop(4))
    assertEquals(head.id, tab("p1").block)
    assertEquals(head.id, tab("p2").block)
    assertNull(tab("p1").closedSource)
    assertEquals(head, tabs.sourceFor(sourceKeyOf("artist_x")))
  }

  @Test
  fun aSourceOpenedNowOnTheSameSearchTakesTheBlockBackAndIsShown() {
    twoBlocks()
    tabs.close(tab("Artist X").id)

    tabs.activate(tab("p3").id)
    tabs.search(artist)

    assertEquals(listOf("Browse", "Artist X", "p1", "p2", "Other", "p3"), titles())
    assertEquals(tab("Artist X").id, tabs.active.value)
    assertEquals(tab("Artist X").id, tab("p1").block)
    assertNull(tab("p2").closedSource)
  }

  @Test
  fun aSearchOnAnUntouchedGridDoesNotReplaceItWhenItTakesABlockBack() {
    twoBlocks()
    tabs.close(tab("Artist X").id)
    tabs.activate(tab("Browse").id)

    tabs.search(artist)

    assertEquals(listOf("Artist X", "p1", "p2", "Browse", "Other", "p3"), titles())
    assertEquals(tab("Artist X").id, tab("p2").block)
  }

  private fun closedABeforeXThenBWithTwoPostsAndAfter() {
    tabs.open(Route.Grid(listOf("artist_a")), background = false)
    tabs.openInBlock(listOf(post("k1")))
    tabs.openInBlock(listOf(post("k2")))
    tabs.open(Route.Grid(listOf("source_x")), background = false)
    tabs.open(Route.Grid(listOf("artist_b")), background = false)
    tabs.openInBlock(listOf(post("b1")))
    tabs.openInBlock(listOf(post("b2")))
    tabs.open(Route.Grid(listOf("after")), background = false)
    tabs.close(tab("Artist A").id)
    assertEquals(listOf("Browse", "k1", "k2", "Source X", "Artist B", "b1", "b2", "After"), titles())
  }

  @Test
  fun aClosedSourceOpenedNowMovesBeforeCurrentBlockAndMovingOnReturnsToOpener() {
    closedABeforeXThenBWithTwoPostsAndAfter()
    tabs.activate(tab("b2").id)

    tabs.search(Route.Grid(listOf("artist_a")))

    assertEquals(listOf("Browse", "Source X", "Artist A", "k1", "k2", "Artist B", "b1", "b2", "After"), titles())
    assertEquals("Artist A", tabs.activeTab.title)
    tabs.next()
    assertEquals("k1", tabs.activeTab.title)
    tabs.next()
    assertEquals("k2", tabs.activeTab.title)
    tabs.next()
    assertEquals("b2", tabs.activeTab.title)
    tabs.next()
    assertEquals("After", tabs.activeTab.title)
  }

  @Test
  fun closingTheLastKeptPostOfAReopenedClosedSourceReturnsToOpener() {
    closedABeforeXThenBWithTwoPostsAndAfter()
    tabs.activate(tab("b2").id)

    tabs.search(Route.Grid(listOf("artist_a")))
    tabs.next()
    tabs.next()
    assertEquals("k2", tabs.activeTab.title)

    tabs.close(tabs.active.value)

    assertEquals("b2", tabs.activeTab.title)
  }

  @Test
  fun anotherSearchLeavesTheClosedBlockAlone() {
    twoBlocks()
    tabs.close(tab("Artist X").id)

    tabs.open(Route.Grid(listOf("someone_else")), background = true)

    assertEquals(listOf("artist_x"), tab("p1").closedSource)
    assertEquals(2, tabs.closedBlock(listOf("artist_x")).size)
    assertTrue(tabs.closedBlock(listOf("someone_else")).isEmpty())
  }

  @Test
  fun newPostsKeptFromTheReopenedSourceGoToTheEndOfItsBlock() {
    twoBlocks()
    tabs.close(tab("Artist X").id)
    tabs.search(artist)

    keep("p4")

    assertEquals(listOf("Browse", "Artist X", "p1", "p2", "p4", "Other", "p3"), titles())
  }

  @Test
  fun aClosedBlockIsSavedAndStaysAfterARestart() {
    twoBlocks()
    tabs.close(tab("Artist X").id)
    store.save(tabs.saved())

    val after = TabsController(store)

    assertEquals(listOf("artist_x"), after.tabs.value.single { it.title == "p1" }.closedSource)
    assertEquals(2, after.closedBlock(listOf("artist_x")).size)
    after.open(artist, background = true)
    assertEquals(listOf("Browse", "Other", "p3", "Artist X", "p1", "p2"), after.tabs.value.map { it.title })
  }

  @Test
  fun aFileWithoutAClosedSourceReadsAsBefore() {
    twoBlocks()
    store.save(tabs.saved())

    assertTrue(!file.read()!!.contains("closedSource"))
    assertNull(TabsController(store).tabs.value.single { it.title == "p1" }.closedSource)
  }

  @Test
  fun aBulkCloseThatLeavesKeptPostsMarksThemToo() {
    twoBlocks()
    val p1 = tab("p1")

    tabs.activate(p1.id)
    tabs.closeAll(tabs.otherTabs())

    assertEquals(listOf("p1"), titles())
    assertEquals(listOf("artist_x"), tab("p1").closedSource)
  }

  @Test
  fun aSourceClosedWithItsKeptPostsLeavesNothingBehind() {
    twoBlocks()
    val head = tab("Artist X")

    tabs.closeAll(listOf(head.id, tab("p1").id, tab("p2").id))

    assertEquals(listOf("Browse", "Other", "p3"), titles())
    assertNull(tab("p3").closedSource)
  }

  @Test
  fun aKeptPostOfAClosedBlockShownFromItsRowBringsTheWholeClosedBlockToTheStart() {
    twoBlocks()
    val head = tab("Artist X").id
    tabs.close(head)
    tabs.activate(tab("p3").id)

    tabs.showAtStart(tab("p2").id)

    assertEquals(listOf("p1", "p2", "Browse", "Other", "p3"), titles())
    assertEquals(tab("p2").id, tabs.active.value)
    assertEquals(head, tab("p1").block)
    assertEquals(listOf("artist_x"), tab("p2").closedSource)
  }

  @Test
  fun undoAfterTheClosedBlockWasMovedPutsTheSourceBackInFrontOfItsPosts() {
    twoBlocks()
    val head = tab("Artist X").id
    val closed = tabs.close(head)!!
    tabs.activate(tab("p3").id)
    tabs.showAtStart(tab("p1").id)
    assertEquals(listOf("p1", "p2", "Browse", "Other", "p3"), titles())

    tabs.reopen(closed)

    assertEquals(listOf("Artist X", "p1", "p2", "Browse", "Other", "p3"), titles())
    assertEquals(tab("Artist X").id, tab("p2").block)
  }

  @Test
  fun aPostKeptFromAPostOfAClosedBlockJoinsTheClosedBlock() {
    twoBlocks()
    tabs.close(tab("Artist X").id)
    tabs.activate(tab("p1").id)

    tabs.openInBlock(listOf(post("p4")))

    assertEquals(listOf("Browse", "p1", "p2", "p4", "Other", "p3"), titles())
    assertEquals(listOf("artist_x"), tab("p4").closedSource)
    assertEquals(3, tabs.closedBlock(listOf("artist_x")).size)
  }

  @Test
  fun aPostClosedFromTheClosedBlockComesBackIntoTheSourceThatTookTheBlockBack() {
    twoBlocks()
    tabs.close(tab("Artist X").id)
    val closedPost = tabs.close(tab("p2").id)!!
    tabs.open(artist, background = true)

    tabs.reopen(closedPost)

    val head = tab("Artist X")
    assertEquals(head.id, tab("p2").block)
    assertNull(tab("p2").closedSource)
  }

  @Test
  fun aPostClosedFromTheClosedBlockComesBackIntoTheSourceThatUndoReopened() {
    twoBlocks()
    val closedSource = tabs.close(tab("Artist X").id)!!
    val closedPost = tabs.close(tab("p2").id)!!

    tabs.reopen(closedSource)
    tabs.reopen(closedPost)

    assertEquals(tab("Artist X").id, tab("p1").block)
    assertEquals(tab("Artist X").id, tab("p2").block)
    assertNull(tab("p2").closedSource)
    assertTrue(tabs.closedBlock(listOf("artist_x")).isEmpty())
  }

  @Test
  fun aLiveSourceShownFromItsRowBringsItsWholeBlockToTheStart() {
    twoBlocks()

    tabs.showAtStart(tab("Other").id)

    assertEquals(listOf("Other", "p3", "Browse", "Artist X", "p1", "p2"), titles())
    assertEquals(tab("Other").id, tabs.active.value)
  }

  @Test
  fun aKeptPostShownFromItsRowBringsItsSourcesBlockToTheStartAndStaysInIt() {
    twoBlocks()

    tabs.showAtStart(tab("p3").id)

    assertEquals(listOf("Other", "p3", "Browse", "Artist X", "p1", "p2"), titles())
    assertEquals(tab("p3").id, tabs.active.value)
    assertEquals(tab("Other").id, tab("p3").block)
  }

  private fun sourceKeyOf(vararg tags: String) = dev.marzahn.sankaku.queue.SourceKey.of(tags.toList())!!
}
