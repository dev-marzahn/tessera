package dev.marzahn.sankaku.features.grid

import dev.marzahn.sankaku.features.books.BookListStart
import dev.marzahn.sankaku.features.books.BookListViewModel
import dev.marzahn.sankaku.features.books.BookSeriesViewModel
import org.koin.core.parameter.parametersOf
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class LaunchLoadsTest {
  private val app = TabLoadsFixture()

  @AfterTest
  fun stop() = app.stop()

  @Test
  fun withASavedSignInEachScreenLoadsOnceSignedIn() = eachScreenLoadsOnce(signedIn = true)

  @Test
  fun withoutASavedSignInEachScreenLoadsOnceSignedOut() = eachScreenLoadsOnce(signedIn = false)

  private fun eachScreenLoadsOnce(signedIn: Boolean) {
    app.start(signedIn)

    app.list(app.koin.koin.get<GridViewModel> { parametersOf(listOf("landscape"), null) }.posts)
    app.list(app.koin.koin.get<BookListViewModel> { parametersOf(BookListStart(BOOK_SEARCH, place = null)) }.books)
    app.show(app.koin.koin.get<BookSeriesViewModel> { parametersOf("s1") }.shown)

    assertEquals(listOf(signedIn), app.asked(TabLoadsFixture.POSTS).filter { it.cursor == null }.map { it.signedIn })
    assertEquals(listOf(signedIn), app.asked(TabLoadsFixture.BOOKS).map { it.signedIn })
    assertEquals(listOf(signedIn), app.asked(TabLoadsFixture.SERIES).map { it.signedIn })
  }

  private companion object {
    val BOOK_SEARCH = listOf("maid")
  }
}
