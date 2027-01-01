package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.Feed
import dev.marzahn.sankaku.data.GridPlace
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.queue.SeenStore
import org.junit.jupiter.api.Tag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

@Tag("queue")
class QueueWallHoldTest {
  private var now = Instant.parse("2026-11-01T12:00:00Z")
  private val clock = object : Clock {
    override fun now() = now
  }
  private val tabs = TabsController(clock = clock)
  private val seen = SeenStore(InMemoryTextFile(), clock)
  private val announced = mutableListOf<String>()
  private val undo = ClosedTabUndo(tabs)
  private val actions = wallActions(tabs, undo, announced::add)

  private fun keep(id: String, from: TabState) {
    val current = tabs.active.value
    val post = Route.Post(id, md5 = null, originTags = emptyList(), label = id, rating = "s")
    tabs.activate(from.id)
    tabs.openInBlock(listOf((from.top as Route.Grid).copy(at = id), post))
    tabs.activate(current)
  }

  private fun tab(title: String) = tabs.tabs.value.single { it.title == title }

  private fun wall(): List<WallBlock> {
    val listing = queueListing(
      tabs.tabs.value, emptyList(), inline = null, query = null, gOnly = false, seen = seen, known = emptyMap(),
    )
    val size = { _: TabState -> SourceSize.Counted(310, more = false) }
    val facts = WallFacts(tabs.active.value, emptyMap(), seen, size, tabs.tagType, keptTime = { null })
    return queueWall(WallPosts(listing, QueueFilter.All, query = null, facts), facts)
  }

  private fun tile(title: String) =
    wall().flatMap { it.tiles }.filterIsInstance<WallTile>().single { it.tab.title == title }

  private fun hold(title: String) = actions.holdOf(tile(title), blurAdult = false)

  private fun source(title: String) = wall().mapNotNull { it.divider.source }.single { it.tab.title == title }

  private fun WallHold.choose(label: String) = entries.single { it.label == label }.choose()

  @Test
  fun markUnseenIsThereForASeenOrALaterPostAndTakesTheMarkOff() {
    tabs.open(Route.Grid(listOf("a")), background = true)
    listOf("seen", "later", "new").forEach { keep(it, tab("A")) }
    now += 1.minutes
    seen.record("seen", null)
    tab("later").markLater()
    now += 1.minutes

    val labels = listOf("seen", "later", "new").map { hold(it).entries.map(WallEntry::label) }
    assertEquals(listOf(listOf("Mark unseen", "Close"), listOf("Mark unseen", "Close"), listOf("Close")), labels)

    listOf("seen", "later").forEach { hold(it).choose("Mark unseen") }

    assertEquals(listOf(WallMark.None, WallMark.None), listOf("seen", "later").map { tile(it).mark })
    assertEquals(listOf("seen marked unseen", "later marked unseen"), announced)
  }

  @Test
  fun aSourceSaysItsOrderSizePlaceAndWhatStaysWhenItCloses() {
    tabs.open(Route.Grid(listOf("a")), background = true)
    val source = tab("A")
    keep("p1", source)
    source.reportPlace(source.top as Route.Grid, GridPlace("post", index = 95))

    val hold = actions.holdOf(source("A"))

    assertEquals("Newest · 96 of 310", hold.line.text)
    assertEquals("Close A · 1 kept stay", hold.entries.single().spoken)
    hold.choose("Close")
    assertEquals("A", undo.pending.value?.closed?.title)
  }

  @Test
  fun aFeedCannotBeClosed() {
    tabs.pinFeeds(listOf(Feed.Following))

    assertEquals(emptyList(), actions.holdOf(source("Following")).entries.map(WallEntry::label))
  }
}
