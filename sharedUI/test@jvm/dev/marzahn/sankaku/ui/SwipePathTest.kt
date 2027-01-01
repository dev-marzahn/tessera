package dev.marzahn.sankaku.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.ScrollWheel
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.LayoutDirection
import dev.marzahn.sankaku.testing.TimedSwipe
import org.junit.jupiter.api.Tag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Tag("viewer")
class SwipePathTest {
  private fun pagerFling(pagerVelocity: Float, fingerPath: List<Float>, layoutDirection: LayoutDirection): Float =
    SwipePath(SLOP).run {
      startAt(fingerPath.first())
      fingerPath.drop(1).forEach(::moveTo)
      releasePager(pagerVelocity, layoutDirection)
    }

  private fun measuredFingerVelocity(swipe: TimedSwipe): Float = VelocityTracker().run {
    addPosition(0, Offset(swipe.startX, 0f))
    swipe.moves.forEach { addPosition(it.atMillis, Offset(it.x, 0f)) }
    addPosition(swipe.liftMillis, Offset(swipe.moves.last().x, 0f))
    calculateVelocity().x
  }

  private fun assertNotFlungBack(swipe: TimedSwipe, pagerVelocity: Float, layoutDirection: LayoutDirection) {
    assertTrue(pagerVelocity < -MIN_FLING_VELOCITY, "the swipe was measured as $pagerVelocity, not as going back")
    val fingerPath = listOf(swipe.startX) + swipe.moves.map { it.x }
    assertEquals(0f, pagerFling(pagerVelocity, fingerPath, layoutDirection), absoluteTolerance = 0f)
  }

  @Test
  fun aSwipeOnThatSlowsAtTheEndIsNotFlungBack() {
    val leftwards = TimedSwipe.SlowsPastHalf
    assertNotFlungBack(leftwards, -measuredFingerVelocity(leftwards), LayoutDirection.Ltr)
    val rightwards = leftwards.mirrored()
    assertNotFlungBack(rightwards, measuredFingerVelocity(rightwards), LayoutDirection.Rtl)
  }

  @Test
  fun aFlickKeepsItsVelocityAlsoWhenTheFingerSlipsBackABit() {
    val leftwards = listOf(300f, 200f, 100f, 105f)
    assertEquals(3000f, pagerFling(3000f, leftwards, LayoutDirection.Ltr))
    assertEquals(-3000f, pagerFling(-3000f, leftwards, LayoutDirection.Rtl))
  }

  @Test
  fun aFingerThatTurnsBackFlingsBack() {
    val leftThenRight = listOf(300f, 100f, 200f)
    val rightThenLeft = listOf(100f, 300f, 200f)
    assertEquals(-3000f, pagerFling(-3000f, leftThenRight, LayoutDirection.Ltr))
    assertEquals(3000f, pagerFling(3000f, rightThenLeft, LayoutDirection.Ltr))
    assertEquals(-3000f, pagerFling(-3000f, rightThenLeft, LayoutDirection.Rtl))
    assertEquals(3000f, pagerFling(3000f, leftThenRight, LayoutDirection.Rtl))
  }

  @Test
  fun aFlingWithNoSwipeOfItsOwnKeepsItsVelocityAfterASwipeTheOtherWay() {
    val path = SwipePath(SLOP)
    path.startAt(300f)
    path.moveTo(100f)
    assertEquals(3000f, path.releasePager(3000f, LayoutDirection.Ltr))
    assertEquals(-3000f, path.releasePager(-3000f, LayoutDirection.Ltr))
  }

  @OptIn(ExperimentalTestApi::class)
  private fun withTrackedSwipes(gestures: ComposeUiTest.(SwipePath) -> Unit) = runDesktopComposeUiTest {
    val path = SwipePath(SLOP)
    setContent { Box(Modifier.fillMaxSize().trackSwipes(path)) }
    gestures(path)
  }

  @Test
  @Tag("heavy")
  @OptIn(ExperimentalTestApi::class)
  fun aMouseDragLeavesALaterFlingItsVelocity() = withTrackedSwipes { path ->
    onRoot().performMouseInput {
      moveTo(center)
      press()
      moveBy(DRAG_LEFT)
      release()
    }
    waitForIdle()
    assertEquals(-3000f, path.releasePager(-3000f, LayoutDirection.Ltr))
  }

  @Test
  @Tag("heavy")
  @OptIn(ExperimentalTestApi::class)
  fun aTouchThePagerNeverTookLeavesALaterScrollItsVelocity() = withTrackedSwipes { path ->
    fun dragLeft() = onRoot().performTouchInput {
      down(center)
      moveBy(DRAG_LEFT)
      up()
    }

    dragLeft()
    waitForIdle()
    assertEquals(0f, path.releasePager(-3000f, LayoutDirection.Ltr), absoluteTolerance = 0f, "the touch's own release")

    dragLeft()
    onRoot().performMouseInput { scroll(-1f, ScrollWheel.Horizontal) }
    waitForIdle()
    assertEquals(-3000f, path.releasePager(-3000f, LayoutDirection.Ltr), "the scroll after a touch")
  }

  private companion object {
    val DRAG_LEFT = Offset(-60f, 0f)
    const val SLOP = 18f
    const val MIN_FLING_VELOCITY = 400f
  }
}
