package dev.marzahn.sankaku.features.grid

import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("viewer")
class ViewerSheetClosingTest {
  private lateinit var sheet: ViewerSheetState

  private fun ComposeUiTest.start() {
    setContent {
      val scope = rememberCoroutineScope()
      sheet = remember { ViewerSheetState(scope, tween(100), flingThreshold = 1200f) }
      LaunchedEffect(Unit) { sheet.update(SheetStops(half = HALF, full = FULL)) }
    }
    waitForIdle()
  }

  private fun ComposeUiTest.closeAtHalf() {
    runOnIdle {
      sheet.dragBy(-HALF)
      sheet.gate(closing = true)
    }
    waitForIdle()
  }

  @Test
  fun aDragDoesNotMoveAClosingSheet() = runComposeUiTest {
    start()
    closeAtHalf()
    runOnIdle {
      assertEquals(0f, sheet.dragBy(-100f))
      assertEquals(0f, sheet.dragBy(100f))
      assertEquals(HALF, sheet.lift)
    }
  }

  @Test
  fun nestedScrollDoesNotMoveAClosingSheetAndKeepsTheDetailsStill() = runComposeUiTest {
    start()
    closeAtHalf()
    val up = Offset(0f, -100f)
    val down = Offset(0f, 100f)
    val fling = Velocity(0f, -5000f)
    runOnIdle {
      for (touched in listOf(true, false)) {
        sheet.touched = touched
        assertEquals(up, sheet.connection.onPreScroll(up, NestedScrollSource.UserInput))
        assertEquals(Offset.Zero, sheet.connection.onPostScroll(Offset.Zero, down, NestedScrollSource.UserInput))
        assertEquals(fling, runBlocking { sheet.connection.onPreFling(fling) })
      }
      sheet.touched = false
    }
    waitForIdle()
    assertEquals(HALF, sheet.lift)
  }

  @Test
  fun noStepOrSpringMovesAClosingSheet() = runComposeUiTest {
    start()
    closeAtHalf()
    runOnIdle {
      assertFalse(sheet.scrollBy(100f))
      assertFalse(sheet.scrollBy(-100f))
      assertFalse(sheet.expand())
      assertFalse(sheet.collapse())
      assertFalse(sheet.animateTo(0f))
      sheet.step()
      sheet.settle(-5000f)
    }
    waitForIdle()
    assertEquals(HALF, sheet.lift)
  }

  @Test
  fun aSheetLeftBetweenStopsSettlesToOneWhenClosingStarts() = runComposeUiTest {
    start()
    runOnIdle {
      sheet.dragBy(-(HALF + 40f))
      sheet.gate(closing = true)
      sheet.settle(-5000f)
    }
    waitForIdle()
    assertEquals(HALF, sheet.lift)
  }

  private companion object {
    const val HALF = 300f
    const val FULL = 600f
  }
}
