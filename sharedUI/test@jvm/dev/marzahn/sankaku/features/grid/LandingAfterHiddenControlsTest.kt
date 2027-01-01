package dev.marzahn.sankaku.features.grid

import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.marzahn.sankaku.testing.runCompositionWithoutUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LandingAfterHiddenControlsTest {
  private val controlsInFrames = mutableListOf<Float>()
  private var sheet by mutableStateOf(sheetLandingAt(SheetStop.Peek))
  private var controlsShown by mutableStateOf(true)

  private fun sheetLandingAt(stop: SheetStop) =
    ViewerSheetState(CoroutineScope(Job()), snap(), flingThreshold = 1200f, isClosing = { false }, initial = stop)

  @Composable
  private fun Viewer() {
    val controls by animateUnlessLandingRaised(sheet, if (controlsShown) 1f else 0f, tween(durationMillis = 160))
    val drawn = controls
    SideEffect { controlsInFrames += drawn }
  }

  private fun framesOfLandingAt(stop: SheetStop, cameFrom: SheetStop = SheetStop.Peek): List<Float> {
    runCompositionWithoutUi {
      sheet = sheetLandingAt(cameFrom)
      setContent { Viewer() }
      change { controlsShown = false }
      assertEquals(0f, controlsInFrames.last())
      controlsInFrames.clear()

      change {
        sheet = sheetLandingAt(stop)
        controlsShown = true
      }
    }
    return controlsInFrames
  }

  @Test
  fun controlsAreInPlaceFromTheFirstFrameOfAPostLandingHalfOpen() =
    assertEquals(setOf(1f), framesOfLandingAt(SheetStop.Half).toSet())

  @Test
  fun controlsAreInPlaceFromTheFirstFrameOfAPostLandingFullyOpen() =
    assertEquals(setOf(1f), framesOfLandingAt(SheetStop.Full).toSet())

  @Test
  fun controlsMoveInOnAPostLandingAtPeekAlsoAfterOneThatLandedOpen() {
    val frames = framesOfLandingAt(SheetStop.Peek, cameFrom = SheetStop.Half)

    assertEquals(0f, frames.first())
    assertTrue(frames.any { it > 0f && it < 1f }, "the controls jumped in: $frames")
    assertEquals(1f, frames.last())
  }
}
