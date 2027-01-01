package dev.marzahn.sankaku.features.books

import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import dev.marzahn.sankaku.api.dto.BookDto
import dev.marzahn.sankaku.data.BookListEntry
import dev.marzahn.sankaku.data.BookListItem
import dev.marzahn.sankaku.tabs.SwipeWays
import kotlinx.coroutines.flow.flowOf
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("books")
class PagedBookResultsTest {
  private val ended = LoadState.NotLoading(endOfPaginationReached = true)
  private val notAskedYet = LoadState.NotLoading(endOfPaginationReached = false)
  private val failed = LoadState.Error(IllegalStateException("offline"))

  private fun waysPastEachOf(
    count: Int,
    page: Int = 1,
    above: LoadState = ended,
    below: LoadState = ended,
    refresh: LoadState = notAskedYet,
  ): List<SwipeWays> {
    val books = List(count) { BookListItem(BookListEntry.Book(BookDto(id = "b$it", nameEn = "Book $it")), page) }
    val pages = flowOf(PagingData.from(books, LoadStates(refresh, prepend = above, append = below)))
    var ways = emptyList<SwipeWays>()
    runComposeUiTest {
      lateinit var results: PagedBookResults
      setContent {
        val items = pages.collectAsLazyPagingItems()
        val listState = rememberLazyGridState()
        results = remember(items, listState) { PagedBookResults(items, listState) { false } }
      }
      waitUntil { results.count == count }
      ways = runOnIdle { List(count, results::waysPast) }
    }
    return ways
  }

  private fun forwardPastTheLast(below: LoadState, refresh: LoadState = notAskedYet) =
    waysPastEachOf(count = 1, below = below, refresh = refresh).last().forward

  private fun backPastTheFirst(above: LoadState, page: Int = 2) =
    waysPastEachOf(count = 1, page = page, above = above).first().back

  @Test
  fun onlyTheEndsOfTheListLeadPastIt() {
    assertEquals(
      listOf(SwipeWays(back = true, forward = false), SwipeWays.None, SwipeWays(back = false, forward = true)),
      waysPastEachOf(count = 3),
    )
    assertEquals(listOf(SwipeWays.Both), waysPastEachOf(count = 1))
  }

  @Test
  fun aPageStillToComeHoldsTheSwipeAndAFailedOneLetsItGo() {
    assertEquals(false, forwardPastTheLast(below = LoadState.Loading))
    assertEquals(false, forwardPastTheLast(below = notAskedYet))
    assertEquals(true, forwardPastTheLast(below = failed))
    assertEquals(true, forwardPastTheLast(below = ended))

    assertEquals(false, backPastTheFirst(above = LoadState.Loading))
    assertEquals(false, backPastTheFirst(above = notAskedYet))
    assertEquals(true, backPastTheFirst(above = failed))
    assertEquals(true, backPastTheFirst(above = ended))
  }

  @Test
  fun aFailedRefreshBringsNoPageToWaitFor() {
    assertEquals(true, forwardPastTheLast(below = notAskedYet, refresh = failed))
  }

  @Test
  fun nothingComesAboveTheFirstPage() {
    assertEquals(true, backPastTheFirst(above = notAskedYet, page = 1))
  }
}
