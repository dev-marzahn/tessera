package dev.marzahn.sankaku.features.grid

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.paging.PagingData
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import dev.marzahn.sankaku.api.dto.PostDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import dev.marzahn.sankaku.testing.awaitUntil
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("grid")
class ShorterReloadTest {
  private fun posts(count: Int) = List(count) { PostDto(id = "p$it", md5 = "m$it", rating = "s", status = "active") }

  @Composable
  private fun Viewer(items: LazyPagingItems<PostDto>, loadedCount: Int, page: Int) {
    val pager = rememberPagerState(initialPage = page) { loadedCount }
    HorizontalPager(
      pager,
      Modifier.fillMaxSize(),
      beyondViewportPageCount = 1,
      key = { items.viewerPageKey(it, ReadingOrder.ListOrder) },
    ) {
      Box(Modifier.fillMaxSize())
    }
  }

  @Test
  fun theViewerSurvivesItsListReloadingShorter() = runDesktopComposeUiTest(width = 400, height = 800) {
    val data = MutableStateFlow(PagingData.from(posts(20)))
    var count = { 0 }
    setContent {
      val items = data.collectAsLazyPagingItems()
      count = { items.itemCount }
      if (items.itemCount > 0) Viewer(items, items.itemCount, page = 18)
    }
    awaitUntil { mainClock.advanceTimeByFrame(); count() == 20 }
    waitForIdle()

    data.value = PagingData.from(posts(19))
    awaitUntil { mainClock.advanceTimeByFrame(); count() == 19 }
    waitForIdle()
  }

  @Test
  fun pastTheEndThereIsNoPostAndTheKeyIsThePage() = runDesktopComposeUiTest {
    val data = MutableStateFlow(PagingData.from(posts(3)))
    lateinit var items: LazyPagingItems<PostDto>
    setContent { items = data.collectAsLazyPagingItems() }
    awaitUntil { mainClock.advanceTimeByFrame(); items.itemCount == 3 }

    assertEquals("p2", items.viewerPageKey(2, ReadingOrder.ListOrder))
    assertEquals(3, items.viewerPageKey(3, ReadingOrder.ListOrder))
    assertEquals("p2", items.peekOrNull(2)?.id)
    assertNull(items.peekOrNull(3))
    assertNull(items.getOrNull(3))
    assertNull(items.peekOrNull(-1))
  }
}
