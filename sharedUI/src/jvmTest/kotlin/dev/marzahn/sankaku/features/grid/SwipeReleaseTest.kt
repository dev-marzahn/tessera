package dev.marzahn.sankaku.features.grid

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.LayoutDirection
import org.junit.jupiter.api.Tag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Tag("viewer")
class SwipeReleaseTest {
  private val moves = listOf(
    TimedMove(3, 270f),
    TimedMove(5, 170f),
    TimedMove(6, 70f),
    TimedMove(10, 69f),
    TimedMove(15, 68f),
    TimedMove(18, 67f),
  )

  private fun fling(
    pagerVelocity: Float,
    fingerPath: List<Float>,
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
  ): Float = SwipePath(SLOP, layoutDirection).run {
    startAt(fingerPath.first())
    fingerPath.drop(1).forEach(::moveTo)
    possibleFling(pagerVelocity)
  }

  private fun measuredFingerVelocity(): Float = VelocityTracker().run {
    addPosition(0, Offset(START, 0f))
    moves.forEach { addPosition(it.atMillis, Offset(it.x, 0f)) }
    addPosition(LIFT_MILLIS, Offset(moves.last().x, 0f))
    calculateVelocity().x
  }

  @Test
  fun aSwipeOnThatSlowsAtTheEndIsNotFlungBack() {
    val pagerVelocity = -measuredFingerVelocity()
    assertTrue(pagerVelocity < -MIN_FLING_VELOCITY, "the swipe was measured as $pagerVelocity, not as going back")

    assertEquals(0f, fling(pagerVelocity, listOf(START) + moves.map { it.x }))
  }

  @Test
  fun aFlickKeepsItsVelocityAlsoWhenTheFingerSlipsBackABit() {
    val leftwards = listOf(300f, 200f, 100f, 105f)
    assertEquals(3000f, fling(3000f, leftwards))
    assertEquals(-3000f, fling(-3000f, leftwards, LayoutDirection.Rtl))
  }

  @Test
  fun aFingerThatTurnsBackFlingsBack() {
    assertEquals(-3000f, fling(-3000f, listOf(300f, 100f, 200f)))
    assertEquals(3000f, fling(3000f, listOf(100f, 300f, 200f)))
  }

  @Test
  @Tag("heavy")
  fun aSwipeOnThatSlowsAtTheEndStaysOnTheNextPost() = phoneViewerTest {
    showViewer(*ViewerPosts.gridful.take(3).toTypedArray())
    openToPeek()
    val finger = press(Offset(START, pictureAboveTheSheet().y))
    finger.moveWithinAFrame(moves)
    finger.lift(LIFT_MILLIS)
    frames(SETTLE_FRAMES)
    assertEquals(1, shownIndex)
  }

  private companion object {
    const val START = 370f
    const val LIFT_MILLIS = 26L
    const val SLOP = 18f
    const val MIN_FLING_VELOCITY = 400f
    const val SETTLE_FRAMES = 60
  }
}
