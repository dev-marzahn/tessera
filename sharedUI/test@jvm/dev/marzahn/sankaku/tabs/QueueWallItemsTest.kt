package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.GridPlace
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PostType
import dev.marzahn.sankaku.queue.SeenStore
import kotlinx.datetime.TimeZone
import org.junit.jupiter.api.Tag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

@Tag("queue")
class QueueWallItemsTest {
  private var now = Instant.parse("2026-11-01T12:00:00Z")
  private val clock = object : Clock {
    override fun now() = now
  }
  private val tabs = TabsController(clock = clock)
  private val seen = SeenStore(InMemoryTextFile(), clock)
  private val known = mutableMapOf<String, TabPost>()
  private val sizes = mutableMapOf<TabId, SourceSize>()

  private fun source(search: String): TabState {
    tabs.open(Route.Grid(listOf(search)), background = false)
    return tabs.tabs.value.last { (it.top as? Route.Grid)?.tags == listOf(search) }
  }

  private fun keep(id: String, from: String? = null, type: PostType? = null, rating: String = "s") {
    val post = Route.Post(id, md5 = null, originTags = emptyList(), label = id, rating = rating)
    if (from == null) tabs.open(post, background = true)
    else tabs.openInBlock(listOf(Route.Grid(listOf(from), at = id), post))
    known[id] = TabPost(favourited = false, lowercaseTags = emptyList(), rating = rating, type = type)
  }

  private fun place(tab: TabState, index: Int?) =
    tab.reportPlace(tab.top as Route.Grid, GridPlace("post", index = index))

  private fun tab(title: String) = tabs.tabs.value.single { it.title == title }

  private fun listing(filter: QueueFilter, gOnly: Boolean = false) = queueListing(
    tabs.tabs.value, emptyList(), inline = null, query = null, gOnly, filter, seen = seen, known = known,
  )

  private fun facts(seen: SeenStore? = this.seen) = WallFacts(
    tabs.active.value,
    known,
    seen,
    { sizes[it.id] },
    tabs.tagType,
    keptTime = { keptTime(it, now, TimeZone.UTC, hours24 = true) },
  )

  private fun posts(
    filter: QueueFilter = QueueFilter.All,
    query: String? = null,
    gOnly: Boolean = false,
    seen: SeenStore? = this.seen,
  ) = WallPosts(listing(filter, gOnly), filter, query, facts(seen))

  private fun wall(
    filter: QueueFilter = QueueFilter.All,
    gOnly: Boolean = false,
    query: String? = null,
  ): List<WallBlock> = queueWall(posts(filter, query, gOnly), facts())

  private fun parts(filter: QueueFilter = QueueFilter.All, query: String? = null): List<WallPart> {
    val closed = closedRows(tabs.closed.value, gOnly = false) { null }
    return wallParts(posts(filter, query), wall(filter, query = query), facts(), closed)
  }

  private fun List<WallBlock>.titles() = flatMap { block -> block.tiles.map { it.tab.title } }

  private fun List<WallBlock>.described() = map { block ->
    val divider = block.divider
    val name = divider.title + if (divider.source?.isNew == true) " NEW" else ""
    (listOf(name) + divider.counts).joinToString(" · ") to block.tiles.map { it.tab.title }
  }

  @Test
  fun aDividerSaysWhatIsKeptAndThePlaceByTheSavedSizeAlone() {
    val a = source("a")
    keep("p1", "a")
    place(a, 95)
    sizes[a.id] = SourceSize.Counted(310, more = false)
    val b = source("b")
    place(b, 160)
    sizes[b.id] = SourceSize.Counted(209, more = true)
    val c = source("c")
    place(c, 4)
    val d = source("d")
    place(d, null)
    sizes[d.id] = SourceSize.About(590)
    val e = source("e")
    sizes[e.id] = SourceSize.About(590)
    source("f")
    tabs.activate(tabs.tabs.value.first().id)

    val wall = wall()

    assertEquals(
      listOf(
        "A · 1 kept · 96 of 310" to listOf("p1"),
        "B · 161 of 209+" to emptyList(),
        "C · place kept" to emptyList(),
        "D · place kept" to emptyList(),
        "E NEW · about 590" to emptyList(),
        "F NEW" to emptyList(),
      ),
      wall.described().drop(1),
    )
    assertEquals(listOf(96f / 310, null, null, null, null, null), wall.drop(1).map { it.divider.source?.progress })
  }

  @Test
  fun postsWithoutASourceStandUnderNoSourceAndAClosedSourceKeepsItsName() {
    source("a")
    keep("p1", "a")
    keep("p2", "a")
    tabs.close(tab("A").id)
    keep("lone1")
    keep("lone2")
    source("feed:following")
    keep("p3", "feed:following")
    tabs.activate(tabs.tabs.value.first().id)

    val described = wall().described()

    assertEquals(
      mapOf(
        "A (closed) · 2 kept" to listOf("p1", "p2"),
        "No source · 2 kept" to listOf("lone1", "lone2"),
        "Following · 1 kept · Feed" to listOf("p3"),
      ),
      described.drop(1).toMap(),
    )
  }

  @Test
  fun eachFilterKeepsTheDividersOfWhatItListsAndCountsIt() {
    source("a")
    keep("p1", "a")
    now += 1.minutes
    seen.record("p1", null)
    keep("p2", "a")
    source("b")
    now += 1.minutes
    keep("p3", "b")
    tab("p3").markLater()
    source("c")

    assertEquals(
      listOf("B · 1 kept, last 12:02" to listOf("p3"), "A · 2 kept, last 12:01" to listOf("p1", "p2")),
      wall(QueueFilter.Kept).described().map { (divider, tiles) -> divider.replace(" NEW", "") to tiles },
    )
    now += 24.hours
    assertEquals(listOf("2 kept, last yesterday"), wall(QueueFilter.Kept).last().divider.counts)
    assertEquals(listOf(listOf("p2")), wall(QueueFilter.Unseen).map { block -> block.tiles.map { it.tab.title } })
    assertEquals(listOf("1 unseen"), wall(QueueFilter.Unseen).single().divider.counts)
    assertEquals(listOf("1 later"), wall(QueueFilter.Later).single().divider.counts)
  }

  @Test
  fun aPostsTileStaysEqualUnderAnotherFilterSoThatItIsNotDrawnAgain() {
    source("a")
    keep("p1", "a")
    keep("p2", "a")

    val tiles = QueueFilter.entries.minus(QueueFilter.Later).map { filter -> wall(filter).flatMap { it.tiles } }

    assertEquals(1, tiles.distinct().size)
    tab("p1").markLater()
    assertEquals(false, tiles.first() == wall().flatMap { it.tiles })
  }

  @Test
  fun theRunTakesExactlyThePostsAFilterLists() {
    source("a")
    keep("seen", "a")
    keep("unseen", "a")
    keep("later", "a")
    keep("adult", "a", rating = "e")
    keep("lone")
    tabs.activate(tab("lone").id)
    keep("from lone", "b")
    now += 1.minutes
    seen.record("seen", null)
    tab("later").markLater()
    tab("from lone").markLater()

    for (gOnly in listOf(false, true)) {
      for (filter in QueueFilter.entries - QueueFilter.All) {
        val taken = posts(filter, gOnly = gOnly).toGoThrough(filter).map { it.title }
        assertEquals(taken, wall(filter, gOnly).titles(), "$filter, G only $gOnly")
      }
    }
    assertEquals(listOf("unseen"), posts(gOnly = true).toGoThrough(QueueFilter.All).map { it.title })
  }

  @Test
  fun aSearchListsTheSourcesItFindsAndTheFoundPostsUnderTheirDividers() {
    source("cat")
    keep("cat asleep", "cat")
    keep("dog", "cat")
    source("sky")
    keep("cat on a roof", "sky")
    source("sea")
    tabs.activate(tabs.tabs.value.first().id)

    assertEquals(
      listOf("Cat" to listOf("cat asleep"), "Sky" to listOf("cat on a roof")),
      wall(query = "cat").map { block -> block.divider.title to block.tiles.map { it.tab.title } },
    )
    assertEquals(listOf("1 found"), wall(query = "roof").single().divider.counts)
    assertEquals(listOf("Cat", "Kept posts · 2", "Cat", "Sky"), parts(query = "cat").map { it.name })
    assertEquals(listOf("cat on a roof"), posts(query = "roof").toGoThrough(QueueFilter.Kept).map { it.title })
    assertEquals(listOf("Nothing in the queue matches “nowhere”"), parts(query = "nowhere").map { it.name })
  }

  @Test
  fun theScrollbarNamesAndReachesEveryPartOfASearchAndOfThePageWithRecentlyClosed() {
    source("cat")
    repeat(5) { keep("cat $it", "cat") }
    source("sky")
    keep("dog", "sky")
    tabs.close(tab("dog").id)
    tabs.activate(tabs.tabs.value.first().id)

    val columns = WallColumns(4, largeFont = false)
    val search = wallRows(parts(query = "cat"), columns)
    val inTheSearch = WallTrack(search, leastLineHeight = 50f, tileHeight = 100f)
    val named = listOf(0, 1, 2, 3, 7).map { inTheSearch.partOf(it).name }
    assertEquals(listOf("Cat", "Kept posts · 5", "Cat", "Cat", "Cat"), named)
    assertEquals(listOf(0, 7), listOf(0f, 1f).map { inTheSearch.placeAt(it, viewport = 100).item })

    val page = wallRows(parts(), columns)
    val onThePage = WallTrack(page, leastLineHeight = 50f, tileHeight = 100f)
    val closedAt = checkNotNull(recentlyClosedItem(page))
    val closedNames = listOf(closedAt - 1, closedAt, closedAt + 1).map { onThePage.partOf(it).name }
    assertEquals(listOf("Sky", "Recently closed", "Recently closed"), closedNames)
    assertEquals(closedAt + 1, onThePage.placeAt(1f, viewport = 100).item)
    assertEquals(null, recentlyClosedItem(search))
  }

  @Test
  fun goingThroughKeptStartsAtTheFirstPostStillWaiting() {
    source("a")
    keep("p1", "a")
    keep("p2", "a")
    keep("p3", "a")
    now += 1.minutes
    seen.record("p1", null)
    tab("p2").markLater()

    assertEquals(tab("p3"), posts(QueueFilter.Kept).start())
    assertEquals(null, posts(QueueFilter.Kept, seen = null).start())

    tabs.goThrough(posts(QueueFilter.Kept), at = tab("p2"))
    assertEquals(tab("p2").id, tabs.active.value)
    assertEquals(KeptRunKind.Kept, tabs.keptRunKind())
  }

  @Test
  fun aTileIsReadAsItsRowWithItsTypeAfterTheTitle() {
    source("a")
    keep("p1", "a", PostType.Video)
    keep("p2", "a", PostType.Gif)
    keep("p3", "a", rating = "e")
    now += 1.minutes
    seen.record("p1", null)
    tab("p2").markLater()
    tabs.activate(tab("p3").id)

    val tiles = wall().flatMap { it.tiles }.filterIsInstance<WallTile>()

    assertEquals(
      listOf(
        "p1, video, kept from A, seen",
        "p2, animated GIF, Later, kept from A",
        "p3, kept from A, R18, current",
      ),
      tiles.map { it.spoken },
    )
    assertEquals(listOf(WallMark.Seen, WallMark.Later, WallMark.None), tiles.map { it.mark })
    assertEquals(listOf("p3"), tiles.filter { it.adult }.map { it.tab.title })
  }

  @Test
  fun aPostWhoseSourceGOnlyHidesDoesNotJoinTheSourceAboveIt() {
    source("a")
    source("rating:e")
    keep("p1", "rating:e")
    tabs.activate(tabs.tabs.value.first().id)

    assertEquals("No source · 1 kept" to listOf("p1"), wall(gOnly = true).described().last())
  }

  @Test
  fun theWallOpensTwoRowsAboveTheCurrentItemAndADividerIsARow() {
    source("a")
    repeat(9) { keep("a$it", "a") }
    source("b")
    repeat(3) { keep("b$it", "b") }

    fun opensAt(title: String, columns: Int): String? {
      tabs.activate(tab(title).id)
      val wall = wall()
      val items = wall.flatMap { block -> listOf(block.divider.title) + block.tiles.map { it.tab.title } }
      return items[openingItem(wallRows(wall, WallColumns(columns, largeFont = false)))]
    }

    assertEquals("a0", opensAt("a8", columns = 4))
    assertEquals("a8", opensAt("b2", columns = 4))
    assertEquals("a6", opensAt("b2", columns = 3))
    assertEquals("a4", opensAt("B", columns = 4))
    assertEquals("Browse", opensAt("A", columns = 4))
  }
}
