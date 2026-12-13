package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.features.grid.Rating
import dev.marzahn.sankaku.queue.QueueKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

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
  fun aClosedSourcesKeptPostsStandUnderARowThatNamesIt() {
    tabs.open(Route.Grid(listOf("a")), background = false)
    keep("p1", "a")
    keep("p2", "a")
    tabs.open(Route.Grid(listOf("b")), background = false)
    keep("p3", "b")
    tabs.close(tabs.tabs.value.single { it.title == "A" }.id)

    assertEquals(
      listOf("1 Browse", "[from A (closed) · 2]", "  2 p1", "  3 p2", "4 B", "  5 p3"),
      rows().described(),
    )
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
    assertEquals("from Following", queueRowSubtitle(kept.tab, current = false, seen = false, rating = null, from = kept.from).text)
    assertEquals("kept from Following", queueRowSubtitle(kept.tab, current = false, seen = false, rating = null, from = kept.from).spoken)
  }

  @Test
  fun gOnlyLeavesOutR15AndR18ItemsAndCountsThem() {
    tabs.open(Route.Grid(listOf("a")), background = false)
    keep("g", "a", rating = "s")
    keep("q", "a", rating = "q")
    keep("e", "a", rating = "e")
    tabs.open(Route.Grid(listOf("b", "rating:e")), background = false)

    assertEquals(listOf("1 Browse", "2 A", "  3 g", "  4 q", "  5 e", "6 B"), rows().described())
    assertEquals(listOf("1 Browse", "2 A", "  3 g", "Hidden 3"), rows(gOnly = true).described())
  }

  @Test
  fun aPostWhoseRatingIsntKnownCountsAsAdultUntilAPageTellsIt() {
    tabs.open(Route.Grid(listOf("a")), background = false)
    keep("p1", "a", rating = null)

    assertEquals(listOf("1 Browse", "2 A", "Hidden 1"), rows(gOnly = true).described())
    val known = mapOf("p1" to TabPost(favourited = false, tags = emptyList(), rating = "s"))
    assertEquals(listOf("1 Browse", "2 A", "  3 p1"), rows(gOnly = true, known = known).described())
  }

  @Test
  fun aGridIsAdultOnlyWhenItsSearchLetsNoGPostThrough() {
    fun adult(vararg tags: String) = isAdult(TabState(TabId("t"), listOf(Route.Grid(tags.toList()))), null)

    assertFalse(adult("a"))
    assertFalse(adult("a", "rating:s"))
    assertFalse(adult("a", "-rating:e"))
    assertTrue(adult("a", "rating:q"))
    assertTrue(adult("a", "-rating:s"))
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
  fun aClosedSourcesKeptPostsAreKeptFromIt() {
    tabs.open(Route.Grid(listOf("a")), background = false)
    keep("p1", "a")
    keep("p2", "a")
    tabs.close(tabs.tabs.value.single { it.title == "A" }.id)

    assertEquals(listOf("Browse null null", "p1 Through A (closed)", "p2 End A (closed)"), rows().lines())
  }

  @Test
  fun theInlineUndoRowDoesntEndTheLine() {
    tabs.open(Route.Grid(listOf("a")), background = false)
    keep("p1", "a")
    keep("p2", "a")
    keep("p3", "a")
    val closedPost = tabs.close(tabs.tabs.value.single { it.title == "p2" }.id)!!

    val rows = queueRows(tabs.tabs.value, tabs.closed.value, inline = closedPost, query = null, gOnly = false) { null }
    assertEquals(listOf("Browse", "A", "  p1", "Closed", "  p3"), rows.described().map { it.replace(Regex("\\d+ "), "") })
    assertEquals(listOf("Browse null null", "A Head null", "p1 Through A", "p3 End A"), rows.lines())
  }

  @Test
  fun keptRowSecondLinesAndSpokenTextMatchScreens() {
    val unseenPost = TabState(TabId("p-unseen"), listOf(post("p1", "s")))
    val seenPost = TabState(TabId("p-seen"), listOf(post("p2", "s")))
    val laterPost = TabState(TabId("p-later"), listOf(post("p3", "s"))).apply { markLater() }
    val unseenBook = TabState(TabId("b-unseen"), listOf(Route.Book("1")))
    val seenBook = TabState(TabId("b-seen"), listOf(Route.Book("2")))
    val laterBook = TabState(TabId("b-later"), listOf(Route.Book("3"))).apply { markLater() }

    val sourcedLines = listOf(
      queueRowSubtitle(laterPost, current = false, seen = true, rating = null, from = "artist_x").text to "Later · from artist_x",
      queueRowSubtitle(seenPost, current = false, seen = true, rating = null, from = "artist_x").text to "from artist_x · seen",
      queueRowSubtitle(unseenPost, current = false, seen = false, rating = null, from = "artist_x").text to "from artist_x",
      queueRowSubtitle(laterBook, current = false, seen = true, rating = null, from = "Books · Maid").text to "Later · book from Books · Maid",
      queueRowSubtitle(seenBook, current = false, seen = true, rating = null, from = "Books · Maid").text to "Book from Books · Maid · seen",
      queueRowSubtitle(unseenBook, current = false, seen = false, rating = null, from = "Books · Maid").text to "Book from Books · Maid",
      queueRowSubtitle(unseenPost, current = false, seen = false, rating = null, from = "artist_x (closed)").text to "from artist_x (closed)",
      queueRowSubtitle(seenPost, current = false, seen = true, rating = null, from = "artist_x (closed)").text to "from artist_x (closed) · seen",
      queueRowSubtitle(laterPost, current = false, seen = true, rating = null, from = "artist_x (closed)").text to "Later · from artist_x (closed)",
    )
    sourcedLines.forEach { (actual, expected) ->
      assertEquals(expected, actual)
      assertFalse(actual.startsWith("Kept"), actual)
    }

    assertEquals("Later, kept from artist_x", queueRowSubtitle(laterPost, current = false, seen = true, rating = null, from = "artist_x").spoken)
    assertEquals("kept from artist_x, seen", queueRowSubtitle(seenPost, current = false, seen = true, rating = null, from = "artist_x").spoken)
    assertEquals("kept from artist_x", queueRowSubtitle(unseenPost, current = false, seen = false, rating = null, from = "artist_x").spoken)
    assertEquals("Later, kept book from Books · Maid", queueRowSubtitle(laterBook, current = false, seen = true, rating = null, from = "Books · Maid").spoken)
    assertEquals("kept book from Books · Maid, seen", queueRowSubtitle(seenBook, current = false, seen = true, rating = null, from = "Books · Maid").spoken)
    assertEquals("kept book from Books · Maid", queueRowSubtitle(unseenBook, current = false, seen = false, rating = null, from = "Books · Maid").spoken)
    assertEquals("kept from artist_x (closed), current", queueRowSubtitle(unseenPost, current = true, seen = false, rating = null, from = "artist_x (closed)").spoken)

    assertEquals("Kept", queueRowSubtitle(unseenPost, current = false, seen = false, rating = null).text)
    assertEquals("Kept · seen", queueRowSubtitle(seenPost, current = false, seen = true, rating = null).text)
    assertEquals("Later · kept", queueRowSubtitle(laterPost, current = false, seen = true, rating = null).text)
    assertEquals("kept", queueRowSubtitle(unseenPost, current = false, seen = false, rating = null).spoken)
    assertEquals("kept, seen", queueRowSubtitle(seenPost, current = false, seen = true, rating = null).spoken)
    assertEquals("Later, kept", queueRowSubtitle(laterPost, current = false, seen = true, rating = null).spoken)

    assertEquals("Kept book", queueRowSubtitle(unseenBook, current = false, seen = false, rating = null).text)
    assertEquals("Kept book · seen", queueRowSubtitle(seenBook, current = false, seen = true, rating = null).text)
    assertEquals("Later · kept book", queueRowSubtitle(laterBook, current = false, seen = true, rating = null).text)
    assertEquals("kept book", queueRowSubtitle(unseenBook, current = false, seen = false, rating = null).spoken)
    assertEquals("kept book, seen", queueRowSubtitle(seenBook, current = false, seen = true, rating = null).spoken)
    assertEquals("Later, kept book", queueRowSubtitle(laterBook, current = false, seen = true, rating = null).spoken)
  }

  @Test
  fun theSubtitleSaysTheKindPlaceSeenRatingAndCurrentInWords() {
    val kept = TabState(TabId("k"), listOf(post("p1", "q")))

    assertEquals("Kept · seen · R15 · current", queueRowSubtitle(kept, current = true, seen = true, rating = Rating.R15).text)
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
          is QueueRow.Item -> "I:${row.tab.id.value}:${row.position}:${row.indented}:${row.adult}:${row.from}:${row.line}:${row.number}:${row.headsBlock}:${row.fold?.let { "${it.head.value}/${it.kept}/${it.seen}/${it.later}/${it.open}/${it.pictures.size}" }}"
          is QueueRow.ClosedBlock -> "C:${row.head.value}:${row.title}:${row.count}:${row.number}:${row.fold?.let { "${it.head.value}/${it.kept}/${it.seen}/${it.later}/${it.open}/${it.pictures.size}" }}"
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

  @Test
  fun queueRowSubtitleCarriesKeptFieldsAndTailWithoutStringParsing() {
    val laterPost = TabState(TabId("p1"), listOf(post("p1", "s")), later = true)
    val subtitle = queueRowSubtitle(laterPost, current = true, seen = true, rating = Rating.R15, from = "artist_x")
    assertEquals(
      QueueSubtitle.Kept(later = true, book = false, from = "artist_x", seen = false, tail = listOf("R15", "current")),
      subtitle,
    )
    val kept = subtitle as QueueSubtitle.Kept
    assertEquals(listOf("from artist_x", "R15", "current"), kept.rest)
    assertEquals(listOf("Later", "from artist_x", "R15", "current"), kept.parts)
    assertEquals("Later · from artist_x · R15 · current", kept.text)
    assertEquals("Later, kept from artist_x, R15, current", kept.spoken)

    val seenPost = TabState(TabId("p2"), listOf(post("p2", "s")))
    val seenSourced = queueRowSubtitle(seenPost, current = false, seen = true, rating = null, from = "artist_x")
    assertEquals(QueueSubtitle.Kept(later = false, book = false, from = "artist_x", seen = true), seenSourced)
    val seenKept = seenSourced as QueueSubtitle.Kept
    assertEquals(listOf("from artist_x", "seen"), seenKept.rest)
    assertEquals(listOf("from artist_x", "seen"), seenKept.parts)
    assertEquals("from artist_x · seen", seenKept.text)
    assertEquals("kept from artist_x, seen", seenKept.spoken)

    val sourcelessPost = queueRowSubtitle(seenPost, current = false, seen = true, rating = null)
    assertEquals(QueueSubtitle.Kept(later = false, book = false, from = null, seen = true), sourcelessPost)
    assertEquals(listOf("Kept", "seen"), (sourcelessPost as QueueSubtitle.Kept).rest)
    assertEquals("Kept · seen", sourcelessPost.text)
    assertEquals("kept, seen", sourcelessPost.spoken)

    val sourcelessLaterPost = queueRowSubtitle(laterPost, current = false, seen = true, rating = null)
    assertEquals(QueueSubtitle.Kept(later = true, book = false, from = null, seen = false), sourcelessLaterPost)
    assertEquals(listOf("kept"), (sourcelessLaterPost as QueueSubtitle.Kept).rest)
    assertEquals(listOf("Later", "kept"), sourcelessLaterPost.parts)

    val book = TabState(TabId("b1"), listOf(Route.Book("1")))
    val seenBook = queueRowSubtitle(book, current = false, seen = true, rating = null, from = "Books · Maid")
    assertEquals(QueueSubtitle.Kept(later = false, book = true, from = "Books · Maid", seen = true), seenBook)
    assertEquals(listOf("Book from Books · Maid", "seen"), (seenBook as QueueSubtitle.Kept).rest)
    assertEquals("Book from Books · Maid · seen", seenBook.text)
    assertEquals("kept book from Books · Maid, seen", seenBook.spoken)

    val laterBook = TabState(TabId("b2"), listOf(Route.Book("2")), later = true)
    val laterBookSub = queueRowSubtitle(laterBook, current = false, seen = true, rating = null, from = "Books · Maid")
    assertEquals(QueueSubtitle.Kept(later = true, book = true, from = "Books · Maid", seen = false), laterBookSub)
    assertEquals(listOf("book from Books · Maid"), (laterBookSub as QueueSubtitle.Kept).rest)
    assertEquals(listOf("Later", "book from Books · Maid"), laterBookSub.parts)

    val sourcelessBook = queueRowSubtitle(book, current = false, seen = false, rating = null)
    assertEquals(QueueSubtitle.Kept(later = false, book = true, from = null, seen = false), sourcelessBook)
    assertEquals(listOf("Kept book"), (sourcelessBook as QueueSubtitle.Kept).rest)
    assertEquals("Kept book", sourcelessBook.text)
    assertEquals("kept book", sourcelessBook.spoken)

    val feed = TabState(TabId("f"), listOf(Route.Grid(listOf("feed:following"))))
    val plain = queueRowSubtitle(feed, current = false, seen = false, rating = null, extra = "2 kept")
    assertEquals(QueueSubtitle.Plain("Feed · 2 kept"), plain)
    assertEquals("Feed · 2 kept", plain.spoken)
  }
}
