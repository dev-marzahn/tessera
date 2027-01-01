package dev.marzahn.sankaku.features.grid

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import dev.marzahn.sankaku.testing.awaitUntil
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class, ExperimentalSharedTransitionApi::class)
@Tag("heavy")
@Tag("viewer")
class ClosingMarksTest {
  private val fixture = GridScreenFixture()
  private val bars = BarInsets(statusTop = STATUS_BAR)
  private val pages = MutableStateFlow(PagingData.from(ViewerPosts.gridful))
  private var shown by mutableStateOf(true)
  private val viewer = ViewerOnScreen(overTouchGrid = true) { shown }

  @BeforeTest
  fun start() = fixture.start()

  @AfterTest
  fun stop() = fixture.stop()

  @Test
  fun theMarksOfAPostClosedFromTheWholeScreenStayOutOfTheStatusBar() = runDesktopComposeUiTest(412, 915) {
    setContent {
      SankakuTheme {
        CompositionLocalProvider(LocalBarInsets provides bars) {
          SharedTransitionLayout { AWholeScreenPostOverTheGrid() }
        }
      }
    }
    awaitUntil {
      mainClock.advanceTimeByFrame()
      onAllNodesWithTag(gridCellTag(CELL_BESIDE_IT)).fetchSemanticsNodes().isNotEmpty()
    }
    waitForIdle()
    mainClock.autoAdvance = false

    val card = viewer.current
    shown = false
    val topsInTheStatusBar = mutableListOf<Float>()
    repeat(FRAMES_TO_LAND) {
      mainClock.advanceTimeByFrame()
      if (card.top < STATUS_BAR) {
        topsInTheStatusBar += card.top
        assertEquals(STATUS_BAR.toFloat(), card.marksCutAt, "the marks show in the status bar, card at ${card.top}")
      }
    }

    assertTrue(topsInTheStatusBar.any { it > 0f }, "the card never left the status bar: $topsInTheStatusBar")
    assertTrue(card.landed, "the card didn't land")
    assertTrue(card.marksCutAt <= card.top, "the marks are cut in their cell, at ${card.marksCutAt}")
  }

  @Composable
  private fun SharedTransitionScope.AWholeScreenPostOverTheGrid() {
    val post = ViewerPosts.gridful.first()
    PostGrid(
      items = pages.collectAsLazyPagingItems(),
      overrides = emptyMap(),
      state = rememberLazyStaggeredGridState(),
      viewer = viewer,
      sharedId = post.id,
      cursor = null,
      onOpen = {},
      onOpenInNewTab = {},
      onToggleFavourite = { _, _ -> false },
      modifier = Modifier.padding(top = 100.dp),
    )
    ViewerVisibility(viewer) {
      Box(Modifier.fillMaxSize().sharedBounds(rememberSharedContentState(cardKey(post.id)), this))
    }
  }

  private companion object {
    const val STATUS_BAR = 48
    const val CELL_BESIDE_IT = 1
    const val FRAMES_TO_LAND = 120
  }
}
