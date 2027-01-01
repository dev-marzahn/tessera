package dev.marzahn.sankaku.demo

import androidx.paging.testing.asSnapshot
import dev.marzahn.sankaku.api.ApiError
import dev.marzahn.sankaku.api.BooksApi
import dev.marzahn.sankaku.api.PostsApi
import dev.marzahn.sankaku.data.BookListEntry
import dev.marzahn.sankaku.data.BookSearch
import dev.marzahn.sankaku.data.BooksRepository
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.desktopPlatformModule
import dev.marzahn.sankaku.di.appModules
import dev.marzahn.sankaku.log.CrashReports
import kotlinx.coroutines.runBlocking
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class DemoBooksTest {
  private val koin = startKoin {
    modules(appModules(desktopPlatformModule(CrashReports(InMemoryTextFile())) { null }, desktopDemoModules()))
  }.koin

  @AfterTest
  fun tearDown() = stopKoin()

  private suspend fun found(vararg tags: String): List<String> =
    koin.get<BooksRepository>().list(BookSearch.searched(tags.toList(), ratingLocked = true)).asSnapshot()
      .map { (it.entry as BookListEntry.Book).book.title }

  @Test
  fun aTagFindsTheBooksWithAPageThatCarriesIt() = runBlocking {
    assertEquals(listOf("Every picture, oldest first"), found("animated"))
    assertEquals(listOf("Fillers", "Portraits", "Landscapes", "Every picture, oldest first"), found("filler"))
    assertEquals(listOf("Fillers", "Portraits", "Landscapes"), found("-animated"))
  }

  @Test
  fun aRowsThumbnailsAreTheBooksFirstPagesInReadingOrder() = runBlocking {
    val api = koin.get<BooksApi>()
    val opened = api.pages("demo-book-pictures").posts
    assertEquals(opened.indices.toList(), opened.map { it.sequence })
    assertEquals(opened.take(4).map { it.id }, api.firstPages("demo-book-pictures", limit = 4).map { it.id })
  }

  private suspend fun bookOf(postId: String): String? =
    koin.get<BooksRepository>().bookOf(koin.get<PostsApi>().full(postId), signedIn = false, ratingLocked = true)?.title

  @Test
  fun aPostOnABooksPageNamesItsBook() = runBlocking {
    assertEquals("Fillers", bookOf("demo-filler-1"))
    assertEquals("Landscapes", bookOf("demo-seed-1-landscape-image"), "a post of the seeded queue")
    assertNull(bookOf("demo-portrait-video"))
  }

  @Test
  fun aBookDemoModeDoesNotHaveIsNotFound() = runBlocking {
    assertEquals(404, assertFailsWith<ApiError.Http> { koin.get<BooksApi>().pages("unknown") }.status)
  }
}
