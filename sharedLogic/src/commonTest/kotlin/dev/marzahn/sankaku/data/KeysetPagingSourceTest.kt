package dev.marzahn.sankaku.data

import androidx.paging.PagingConfig
import androidx.paging.PagingSource.LoadResult
import androidx.paging.testing.TestPager
import dev.marzahn.sankaku.api.dto.Meta
import dev.marzahn.sankaku.api.dto.Page
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class KeysetPagingSourceTest {
  private val config = PagingConfig(pageSize = 2, initialLoadSize = 2, prefetchDistance = 2, enablePlaceholders = false)

  @Test
  fun aRefreshStartsANewListWhereEveryPostShowsAgain() = runTest {
    val source = { KeysetPagingSource({ it }) { Page(listOf("a"), Meta(next = null)) } }

    val first = assertIs<LoadResult.Page<PageCursor, String>>(TestPager(config, source()).refresh())
    val again = assertIs<LoadResult.Page<PageCursor, String>>(TestPager(config, source()).refresh())

    assertEquals(listOf("a"), first.data)
    assertEquals(listOf("a"), again.data)
  }

  @Test
  fun skippingEmptyPagesStopsAfterAFew() = runTest {
    var loads = 0
    val source = KeysetPagingSource<String>({ it }) { cursor ->
      loads++
      Page(emptyList(), Meta(next = "more${cursor.number}"))
    }

    val first = assertIs<LoadResult.Page<PageCursor, String>>(TestPager(config, source).refresh())

    assertEquals(emptyList(), first.data)
    assertEquals(KeysetPagingSource.MAX_EMPTY_PAGES + 1, loads)
  }
}
