package dev.marzahn.sankaku.features.grid

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.zIndex
import dev.marzahn.sankaku.shell.BackOverrides
import dev.marzahn.sankaku.ui.components.BackButton
import org.junit.jupiter.api.Tag
import org.koin.core.context.GlobalContext
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("viewer")
class ReopenedViewerClosesTest {
  private val fixture = GridScreenFixture()

  @BeforeTest
  fun start() = fixture.start()

  @AfterTest
  fun stop() = fixture.stop()

  @Test
  fun escClosesAViewerReopenedMidClose() = assertReopenedViewerCloses {
    with(fixture) { press(Key.Escape) }
  }

  @Test
  fun theBackButtonClosesAViewerReopenedMidClose() = assertReopenedViewerCloses {
    onNodeWithText("Back").performClick()
  }

  @Test
  fun aClickBesideTheCardClosesAViewerReopenedMidClose() = assertReopenedViewerCloses {
    onRoot().performMouseInput { click(Offset(BESIDE_THE_CARD_X, centerY)) }
  }

  private fun assertReopenedViewerCloses(close: ComposeUiTest.() -> Unit) =
    runDesktopComposeUiTest(width = 1280, height = 832) {
      with(fixture) {
        showGrid {
          val overrides = GlobalContext.get().get<BackOverrides>()
          BackButton(onClick = { overrides.backOr {} }, modifier = Modifier.zIndex(1f))
        }
        val cell = onNodeWithTag(gridCellTag(0)).fetchSemanticsNode().boundsInRoot.center
        FRAMES_INTO_THE_CLOSE.forEach { frames ->
          onRoot().performMouseInput { click(cell) }
          waitForIdle()
          reopenMidClose(cell, frames)
          assertTrue(viewerOpen(), "the post didn't reopen $frames frames after Esc")

          close()
          waitForIdle()

          assertFalse(viewerOpen(), "the viewer reopened $frames frames after Esc didn't close")
        }
      }
    }

  private fun ComposeUiTest.reopenMidClose(cell: Offset, frames: Int) {
    with(fixture) {
      assertTrue(viewerOpen(), "the post didn't open before Esc")
      mainClock.autoAdvance = false
      press(Key.Escape)
      repeat(frames) { mainClock.advanceTimeByFrame() }
      assertTrue(viewerOpen(), "the viewer was already gone $frames frames after Esc")
    }
    onRoot().performMouseInput { click(cell) }
    mainClock.autoAdvance = true
    waitForIdle()
  }

  private companion object {
    val FRAMES_INTO_THE_CLOSE = listOf(10, 13)
    const val BESIDE_THE_CARD_X = 20f
  }
}
