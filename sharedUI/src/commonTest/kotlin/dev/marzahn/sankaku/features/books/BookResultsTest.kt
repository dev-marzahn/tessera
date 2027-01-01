package dev.marzahn.sankaku.features.books

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import dev.marzahn.sankaku.api.dto.BookDto
import dev.marzahn.sankaku.api.dto.SeriesSummaryDto
import dev.marzahn.sankaku.data.BookListEntry
import dev.marzahn.sankaku.data.BookListItem
import dev.marzahn.sankaku.data.BookPlace
import dev.marzahn.sankaku.tabs.SwipeWays
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BookResultsTest {
  private val one = BookDto(id = "1", nameEn = "One")
  private val two = BookDto(id = "2", nameEn = "Two")
  private val three = BookDto(id = "3", nameEn = "Three")

  private class ListResults(private val books: List<ResultBook>) : BookResults() {
    override val count get() = books.size
    override val locked get() = false

    override fun bookAt(index: Int) = books.getOrNull(index)

    override fun peek(index: Int) = books.getOrNull(index)

    override suspend fun reveal(index: Int) = Unit
  }

  @Test
  fun theNextBookInASeriesIsTheOneAfterInSeriesOrder() {
    val series = listOf(one, two, three)
    assertEquals(two, nextInSeries(series, "1"))
    assertEquals(three, nextInSeries(series, "2"))
    assertNull(nextInSeries(series, "3"), "the last has no next")
    assertNull(nextInSeries(listOf(one, three), "2"))
  }

  @Test
  fun aSeriesRowIsTheBookItShowsInItsSeries() {
    val series = SeriesSummaryDto(id = "s", poolCount = 3)
    assertEquals(ResultBook(one, "s"), BookListItem(BookListEntry.Series(series, one), page = 1).asResult())
    assertEquals(ResultBook(two), BookListItem(BookListEntry.Book(two), page = 1).asResult())
  }

  @Test
  fun movingBetweenResultsKeepsTheOpeningAndChangesTheBook() {
    val reader = BookReader { _, _ -> }
    val results = ListResults(listOf(ResultBook(one), ResultBook(two, "s")))
    reader.open(results, 0)
    val opening = reader.session.value!!.opening
    reader.showing(1, OpenBook("2", "Two"))
    val session = reader.session.value!!
    assertEquals(OpenBook("2", "Two") to 1, session.book to session.index)
    assertEquals(opening, session.opening)
    assertEquals(OpenBook("2", "Two"), reader.shown.value)
    reader.showing(1, OpenBook("3", "Three"))
    assertEquals(OpenBook("3", "Three") to 1, reader.session.value!!.let { it.book to it.index })
    reader.open(results, 0)
    assertEquals(opening + 1, reader.session.value!!.opening, "a new opening")
    reader.close()
    assertNull(reader.session.value)
    assertNull(reader.shown.value)
  }

  @Test
  fun eachMoveSendsTheBookLeftOnceAndOnlyIfItMoved() {
    val sent = mutableListOf<Pair<String, Int>>()
    val reader = BookReader { id, place -> sent += id to place.sequence }
    val results = ListResults(listOf(ResultBook(one), ResultBook(two), ResultBook(three)))
    reader.open(results, 0)
    reader.report("1", BookPlace(sequence = 3, page = 4, pages = 10))
    reader.report("1", BookPlace(sequence = 5, page = 6, pages = 10))
    reader.showing(1, OpenBook("2", "Two"))
    assertEquals(listOf("1" to 5), sent)
    reader.showing(2, OpenBook("3", "Three"))
    reader.report("3", BookPlace(sequence = 1, page = 2, pages = 10))
    reader.close()
    assertEquals(listOf("1" to 5, "3" to 1), sent)
  }

  @Test
  fun aSeriesListAndTheContinueReadingShelfLeadOutOnlyPastTheirOwnEnds() {
    val onlyBack = SwipeWays(back = true, forward = false)
    val onlyForward = SwipeWays(back = false, forward = true)
    val bothWays = SwipeWays(back = true, forward = true)
    val waysOutOf = mapOf(
      listOf(one, two, three) to listOf(onlyBack, SwipeWays.None, onlyForward),
      listOf(one) to listOf(bothWays),
    )
    for ((books, waysOut) in waysOutOf) {
      val series = SeriesBookResults(books, seriesId = "s", LazyGridState()) { false }
      val shelf = ShelfResults(LazyListState()) { false }.also { it.books = books }
      for (results in listOf(series, shelf)) {
        assertEquals(waysOut, List(results.count, results::waysPast))
        assertNull(results.bookAt(-1))
        assertNull(results.bookAt(books.size))
      }
    }
  }

  @Test
  fun aBookOpenedFromAPostLeadsOutBothWaysAsTheOnlyBookOfAListDoes() {
    val fromAPost = ReaderSession(OpenBook("1", "One"))
    val onlyOneListed = ReaderSession(OpenBook("1", "One"), ListResults(listOf(ResultBook(one))))
    val secondOfThree = ReaderSession(OpenBook("2", "Two"), ListResults(listOf(one, two, three).map { ResultBook(it) }))
    assertEquals(SwipeWays(back = true, forward = true), fromAPost.waysPast(0))
    assertEquals(SwipeWays(back = true, forward = true), onlyOneListed.waysPast(0))
    assertEquals(SwipeWays(back = false, forward = false), secondOfThree.waysPast(1))
  }

  @Test
  fun aBookOpenedOnItsOwnHasNoResults() {
    val reader = BookReader { _, _ -> }
    reader.open("1", "One")
    reader.showing(1, OpenBook("2", "Two"))
    assertEquals(ReaderSession(OpenBook("1", "One"), opening = 1), reader.session.value)
  }

  @Test
  fun theStripFadesInOverTheSecondHalfAndTheBlackOverTheFirstQuarter() {
    assertEquals(0f, stripAlpha(0.5f))
    assertEquals(1f, stripAlpha(1f))
    assertEquals(1f, stripAlpha(1.05f), "the spring's overshoot holds")
    assertEquals(0f, frameAlpha(-0.02f), "the close's undershoot holds")
    assertEquals(1f, frameAlpha(0.25f))
  }
}
