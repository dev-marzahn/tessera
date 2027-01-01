package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.features.grid.Rating
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.queue.SeenStore
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class QueueRowsTest {
  private val tabs = TabsController()

  private fun post(id: String, rating: String?) =
    Route.Post(id, md5 = null, originTags = emptyList(), label = id, rating = rating)

  private fun keep(id: String, from: String, rating: String? = "s") =
    tabs.openInBlock(listOf(Route.Grid(listOf(from), at = id), post(id, rating)))

  private fun rows(gOnly: Boolean = false, query: String? = null, known: Map<String, TabPost> = emptyMap()) =
    queueRows(tabs.tabs.value, emptyList(), inline = null, query, gOnly) { tab ->
      (tab.top as? Route.Post)?.let { known[it.id] }
    }

  private fun List<QueueRow>.described() = map { row ->
    when (row) {
      is QueueRow.Item -> (if (row.indented) "  " else "") +
        (if (row.tab.kind == QueueKind.Feed) "" else "${row.position + 1} ") + row.tab.title
      is QueueRow.HiddenByGOnly -> "Hidden ${row.count}"
      is QueueRow.Inline -> "Closed"
      is QueueRow.ClosedBlock -> "[${row.title} · ${row.count}]"
    }
  }

  @Test
  fun theClosedRowIsListedOnlyWithAPostThatIs() {
    tabs.open(Route.Grid(listOf("a")), background = false)
    keep("g", "a", rating = "s")
    keep("elf", "a", rating = "e")
    tabs.close(tabs.tabs.value.single { it.title == "A" }.id)

    assertEquals(listOf("1 Browse", "[from A (closed) · 2]", "  2 g", "  3 elf"), rows().described())
    assertEquals(listOf("1 Browse", "[from A (closed) · 2]", "  2 g", "Hidden 1"), rows(gOnly = true).described())

    tabs.close(tabs.tabs.value.single { it.title == "g" }.id)
    assertEquals(listOf("1 Browse", "Hidden 1"), rows(gOnly = true).described())
    assertEquals(listOf("[from A (closed) · 1]", "  2 elf"), rows(query = "elf").described())
    assertEquals(emptyList(), rows(query = "zzz").described())
  }

  @Test
  fun keptPostsAreIndentedUnderTheirSourceAndAFeedIsListedWhereItStands() {
    tabs.open(Route.Grid(listOf("a")), background = false)
    keep("p1", "a")
    tabs.open(Route.Grid(listOf("feed:following")), background = false)
    keep("p2", "feed:following")
    tabs.open(Route.Grid(listOf("b")), background = false)

    val rows = rows()
    assertEquals(listOf("1 Browse", "2 A", "  3 p1", "Following", "  4 p2", "5 B"), rows.described())
    val kept = rows.filterIsInstance<QueueRow.Item>().single { it.tab.title == "p2" }
    assertEquals("Following", kept.from)
    assertEquals(BlockLine.End, kept.line)
    assertEquals(BlockLine.Head, rows.filterIsInstance<QueueRow.Item>().single { it.tab.title == "Following" }.line)
    assertEquals(
      "from Following",
      queueRowSubtitle(kept.tab, current = false, seen = false, rating = null, from = kept.from).text,
    )
    assertEquals(
      "kept from Following",
      queueRowSubtitle(kept.tab, current = false, seen = false, rating = null, from = kept.from).spoken,
    )
  }

  @Test
  fun aPostWhoseRatingIsntKnownCountsAsAdultUntilAPageTellsIt() {
    tabs.open(Route.Grid(listOf("a")), background = false)
    keep("p1", "a", rating = null)

    assertEquals(listOf("1 Browse", "2 A", "Hidden 1"), rows(gOnly = true).described())
    val known = mapOf("p1" to TabPost(favourited = false, lowercaseTags = emptyList(), rating = "s"))
    assertEquals(listOf("1 Browse", "2 A", "  3 p1"), rows(gOnly = true, known = known).described())
  }

  @Test
  fun aGridIsAdultOnlyWhenItsSearchLetsNoGPostThrough() = runTest {
    val cases = Exhaustive.of(
      listOf("a") to false,
      listOf("a", "rating:s") to false,
      listOf("a", "-rating:e") to false,
      listOf("a", "rating:q") to true,
      listOf("a", "-rating:s") to true,
    )
    checkAll(cases) { (tags, expected) ->
      assertEquals(expected, isAdult(TabState(TabId("t"), listOf(Route.Grid(tags))), null), "$tags")
    }
  }

  @Test
  fun aFindKeepsRealPositionsAndKeptPostsUnderTheirListedHead() {
    tabs.open(Route.Grid(listOf("blue_hair")), background = false)
    keep("p1", "blue_hair")
    tabs.open(Route.Grid(listOf("red")), background = false)

    assertEquals(listOf("2 Blue Hair"), rows(query = "blue hair").described())
    assertEquals(listOf("3 p1"), rows(query = "p1").described())
  }

  private fun List<QueueRow>.lines() = filterIsInstance<QueueRow.Item>().map { "${it.tab.title} ${it.line} ${it.from}" }

  @Test
  fun aLineRunsFromEachHeadThroughItsListedKeptPosts() {
    tabs.open(Route.Grid(listOf("a")), background = false)
    keep("p1", "a")
    keep("p2", "a", rating = "e")
    keep("p3", "a")
    tabs.open(Route.Grid(listOf("b")), background = false)
    keep("p4", "b", rating = "e")

    assertEquals(
      listOf("Browse null null", "A Head null", "p1 Through A", "p2 Through A", "p3 End A", "B Head null", "p4 End B"),
      rows().lines(),
    )
    assertEquals(
      listOf("Browse null null", "A Head null", "p1 Through A", "p3 End A", "B null null"),
      rows(gOnly = true).lines(),
    )
  }

  @Test
  fun theInlineUndoRowDoesntEndTheLine() {
    tabs.open(Route.Grid(listOf("a")), background = false)
    keep("p1", "a")
    keep("p2", "a")
    keep("p3", "a")
    val closedPost = tabs.close(tabs.tabs.value.single { it.title == "p2" }.id)!!

    val rows = queueRows(tabs.tabs.value, tabs.closed.value, inline = closedPost, query = null, gOnly = false) { null }
    assertEquals(
      listOf("Browse", "A", "  p1", "Closed", "  p3"),
      rows.described().map { it.replace(Regex("\\d+ "), "") },
    )
    assertEquals(listOf("Browse null null", "A Head null", "p1 Through A", "p3 End A"), rows.lines())
  }

  @Test
  fun keptRowSecondLinesAndSpokenTextMatchScreens() = runTest {
    data class Case(
      val book: Boolean,
      val later: Boolean,
      val seen: Boolean,
      val from: String?,
      val current: Boolean = false,
      val rating: Rating? = null,
      val expected: QueueSubtitle.Kept,
      val text: String,
      val spoken: String,
    )
    val cases = Exhaustive.of(
      Case(
        book = false, later = true, seen = true, from = "artist_x",
        expected = QueueSubtitle.Kept(later = true, book = false, from = "artist_x", seen = false),
        text = "Later · from artist_x", spoken = "Later, kept from artist_x",
      ),
      Case(
        book = false, later = true, seen = true, from = "artist_x", current = true, rating = Rating.R15,
        expected = QueueSubtitle.Kept(
          later = true,
          book = false,
          from = "artist_x",
          seen = false,
          tail = listOf("R15", "current"),
        ),
        text = "Later · from artist_x · R15 · current", spoken = "Later, kept from artist_x, R15, current",
      ),
      Case(
        book = false, later = false, seen = true, from = "artist_x",
        expected = QueueSubtitle.Kept(later = false, book = false, from = "artist_x", seen = true),
        text = "from artist_x · seen", spoken = "kept from artist_x, seen",
      ),
      Case(
        book = false, later = false, seen = false, from = "artist_x",
        expected = QueueSubtitle.Kept(later = false, book = false, from = "artist_x", seen = false),
        text = "from artist_x", spoken = "kept from artist_x",
      ),
      Case(
        book = true, later = true, seen = true, from = "Books · Maid",
        expected = QueueSubtitle.Kept(later = true, book = true, from = "Books · Maid", seen = false),
        text = "Later · book from Books · Maid", spoken = "Later, kept book from Books · Maid",
      ),
      Case(
        book = true, later = false, seen = true, from = "Books · Maid",
        expected = QueueSubtitle.Kept(later = false, book = true, from = "Books · Maid", seen = true),
        text = "Book from Books · Maid · seen", spoken = "kept book from Books · Maid, seen",
      ),
      Case(
        book = true, later = false, seen = false, from = "Books · Maid",
        expected = QueueSubtitle.Kept(later = false, book = true, from = "Books · Maid", seen = false),
        text = "Book from Books · Maid", spoken = "kept book from Books · Maid",
      ),
      Case(
        book = false, later = false, seen = false, from = "artist_x (closed)", current = true,
        expected = QueueSubtitle.Kept(
          later = false,
          book = false,
          from = "artist_x (closed)",
          seen = false,
          tail = listOf("current"),
        ),
        text = "from artist_x (closed) · current", spoken = "kept from artist_x (closed), current",
      ),
      Case(
        book = false, later = false, seen = true, from = "artist_x (closed)",
        expected = QueueSubtitle.Kept(later = false, book = false, from = "artist_x (closed)", seen = true),
        text = "from artist_x (closed) · seen", spoken = "kept from artist_x (closed), seen",
      ),
      Case(
        book = false, later = true, seen = true, from = "artist_x (closed)",
        expected = QueueSubtitle.Kept(later = true, book = false, from = "artist_x (closed)", seen = false),
        text = "Later · from artist_x (closed)", spoken = "Later, kept from artist_x (closed)",
      ),
      Case(
        book = false, later = false, seen = false, from = null,
        expected = QueueSubtitle.Kept(later = false, book = false, from = null, seen = false),
        text = "Kept", spoken = "kept",
      ),
      Case(
        book = false, later = false, seen = true, from = null,
        expected = QueueSubtitle.Kept(later = false, book = false, from = null, seen = true),
        text = "Kept · seen", spoken = "kept, seen",
      ),
      Case(
        book = false, later = true, seen = true, from = null,
        expected = QueueSubtitle.Kept(later = true, book = false, from = null, seen = false),
        text = "Later · kept", spoken = "Later, kept",
      ),
      Case(
        book = true, later = false, seen = false, from = null,
        expected = QueueSubtitle.Kept(later = false, book = true, from = null, seen = false),
        text = "Kept book", spoken = "kept book",
      ),
      Case(
        book = true, later = false, seen = true, from = null,
        expected = QueueSubtitle.Kept(later = false, book = true, from = null, seen = true),
        text = "Kept book · seen", spoken = "kept book, seen",
      ),
      Case(
        book = true, later = true, seen = true, from = null,
        expected = QueueSubtitle.Kept(later = true, book = true, from = null, seen = false),
        text = "Later · kept book", spoken = "Later, kept book",
      ),
    )
    checkAll(cases) { case ->
      val route = if (case.book) Route.Book("1") else post("p1", "s")
      val tab = TabState(TabId("t"), listOf(route), later = case.later)
      val subtitle =
        queueRowSubtitle(tab, current = case.current, seen = case.seen, rating = case.rating, from = case.from)
      assertEquals(case.expected, subtitle, "$case")
      assertEquals(case.text, subtitle.text, "$case")
      assertEquals(case.spoken, subtitle.spoken, "$case")
    }
  }

  @Test
  fun aFeedRowSubtitleIsPlainWithItsExtra() {
    val feed = TabState(TabId("f"), listOf(Route.Grid(listOf("feed:following"))))
    val plain = queueRowSubtitle(feed, current = false, seen = false, rating = null, extra = "2 kept")
    assertEquals(QueueSubtitle.Plain("Feed · 2 kept"), plain)
    assertEquals("Feed · 2 kept", plain.spoken)
  }

  @Test
  fun theSubtitleSaysTheKindPlaceSeenRatingAndCurrentInWords() {
    val kept = TabState(TabId("k"), listOf(post("p1", "q")))

    assertEquals(
      "Kept · seen · R15 · current",
      queueRowSubtitle(kept, current = true, seen = true, rating = Rating.R15).text,
    )
    assertEquals("Kept", queueRowSubtitle(kept, current = false, seen = false, rating = Rating.G).text)
    val source = TabState(TabId("s"), listOf(Route.Grid(listOf("a"))))
    assertEquals("Grid", queueRowSubtitle(source, current = false, seen = false, rating = null).text)
    val popular = TabState(TabId("o"), listOf(Route.Grid(listOf("order:popularity", "artist_x"))))
    assertEquals("Grid · popular", queueRowSubtitle(popular, current = false, seen = false, rating = null).text)
    val feed = TabState(TabId("f"), listOf(Route.Grid(listOf("feed:for-you"))))
    assertEquals("Feed · current", queueRowSubtitle(feed, current = true, seen = false, rating = null).text)
  }

  @Test
  fun aSourceThatLoadedOnePostSaysOnePost() {
    val grid = Route.Grid(listOf("order:popularity", "artist_x"))
    val source = TabState(TabId("s"), listOf(grid))
    source.reportMosaic(grid, QueueMosaic(listOf(QueueThumb("m0", "s")), posts = 1))

    assertEquals("Grid · popular · 1 post", queueRowSubtitle(source, current = false, seen = false, rating = null).text)
    assertEquals("Popular · 1 post", sourceLine(source, progress = null, current = false, rating = null))
  }

  @Test
  fun queueListingMatchesQueueRowsForAllFoldedAndUnfolded() {
    tabs.open(Route.Grid(listOf("a")), background = false)
    keep("p1", "a", rating = "s")
    keep("p2", "a", rating = "s")
    keep("p3", "a", rating = "s")
    val inlineClosed = tabs.close(tabs.tabs.value.single { it.title == "p2" }.id)!!

    tabs.open(Route.Grid(listOf("b")), background = false)
    keep("b1", "b", rating = "s")
    keep("b2", "b", rating = "e")
    tabs.close(tabs.tabs.value.single { it.title == "B" }.id)

    tabs.open(Route.Grid(listOf("rating:e", "adult_only")), background = false)
    tabs.open(Route.Grid(listOf("rating:e", "adult_with_safe")), background = false)
    tabs.openInBlock(listOf(Route.Grid(listOf("rating:e", "adult_with_safe"), at = "s1"), post("s1", "s")))
    tabs.openInBlock(listOf(Route.Grid(listOf("rating:e", "adult_with_safe"), at = "s2"), post("s2", "s")))

    val openHead = tabs.tabs.value.single { it.title == "A" }.id
    val snapshot = { rows: List<QueueRow> ->
      rows.map { row ->
        when (row) {
          is QueueRow.Item ->
            "I:${row.tab.id.value}:${row.position}:${row.indented}:${row.adult}:${row.from}:" +
              "${row.line}:${row.number}:${row.headsBlock}:" +
              "${row.fold?.let { "${it.head.value}/${it.kept}/${it.label}/${it.open}/${it.pictures.size}" }}"
          is QueueRow.ClosedBlock ->
            "C:${row.head.value}:${row.title}:${row.count}:${row.number}:" +
              "${row.fold?.let { "${it.head.value}/${it.kept}/${it.label}/${it.open}/${it.pictures.size}" }}"
          is QueueRow.Inline -> "U:${row.closed.key}"
          is QueueRow.HiddenByGOnly -> "H:${row.count}"
        }
      }
    }

    for (gOnly in listOf(false, true)) {
      for (open in listOf(null, emptySet(), setOf(openHead))) {
        val fromListing = queueListing(
          tabs = tabs.tabs.value,
          closed = tabs.closed.value,
          inline = inlineClosed,
          query = null,
          gOnly = gOnly,
          filter = QueueFilter.All,
          open = open,
          seen = SeenStore(InMemoryTextFile()),
        ).rows
        val fromRows = queueRows(
          tabs = tabs.tabs.value,
          closed = tabs.closed.value,
          inline = inlineClosed,
          query = null,
          gOnly = gOnly,
          filter = QueueFilter.All,
          open = open,
        ) { null }
        assertEquals(snapshot(fromRows), snapshot(fromListing), "gOnly=$gOnly open=$open")
      }
    }
  }
}
