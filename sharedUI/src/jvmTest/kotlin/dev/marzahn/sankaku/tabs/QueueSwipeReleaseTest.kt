package dev.marzahn.sankaku.tabs

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.HistoricalChange
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.unit.LayoutDirection
import dev.marzahn.sankaku.testing.PHONE_WIDTH
import dev.marzahn.sankaku.testing.TimedMove
import dev.marzahn.sankaku.testing.TimedSwipe
import org.junit.jupiter.api.Tag
import kotlin.test.Test
import kotlin.test.assertEquals

@Tag("queue")
class QueueSwipeReleaseTest {
  @OptIn(ExperimentalComposeUiApi::class)
  private fun touchEvent(moves: List<TimedMove>): PointerInputChange {
    val latest = moves.last()
    return PointerInputChange(
      id = PointerId(0),
      uptimeMillis = latest.atMillis,
      position = Offset(latest.x, 0f),
      pressed = true,
      previousUptimeMillis = 0,
      previousPosition = Offset.Zero,
      previousPressed = true,
      isInitiallyConsumed = false,
    ).copy(historical = moves.dropLast(1).map { HistoricalChange(it.atMillis, Offset(it.x, 0f)) })
  }

  private fun moveAfter(swipe: TimedSwipe, layoutDirection: LayoutDirection, movesPerEvent: Int): QueueMove {
    val track = QueueSwipeTrack(swipe.startX, downMillis = 0, SLOP, SwipeWays.Both, layoutDirection)
    swipe.moves.chunked(movesPerEvent).forEach { moves -> track.follow(touchEvent(moves)) { it.x } }
    return swipeTarget(
      track.travelled,
      track.releaseVelocity(),
      PHONE_WIDTH.toFloat(),
      MIN_FLING_VELOCITY,
      hasPrevious = true,
      hasNext = true,
    )
  }

  private fun assertMoves(leftwards: TimedSwipe, next: QueueMove, previous: QueueMove) {
    val rightwards = leftwards.mirrored()
    for (perEvent in listOf(1, leftwards.moves.size)) {
      val batch = "$perEvent moves per event"
      assertEquals(next, moveAfter(leftwards, LayoutDirection.Ltr, perEvent), "on, left to right, $batch")
      assertEquals(previous, moveAfter(rightwards, LayoutDirection.Ltr, perEvent), "back, left to right, $batch")
      assertEquals(next, moveAfter(rightwards, LayoutDirection.Rtl, perEvent), "on, right to left, $batch")
      assertEquals(previous, moveAfter(leftwards, LayoutDirection.Rtl, perEvent), "back, right to left, $batch")
    }
  }

  @Test
  fun aSwipeThatSlowsPastHalfTheWidthMoves() =
    assertMoves(TimedSwipe.SlowsPastHalf, next = QueueMove.Next, previous = QueueMove.Previous)

  @Test
  fun aSwipeThatSlowsShortOfHalfTheWidthStays() =
    assertMoves(TimedSwipe.SlowsShortOfHalf, next = QueueMove.Stay, previous = QueueMove.Stay)

  @Test
  fun aFingerThatTurnsBackPastHalfTheWidthStays() =
    assertMoves(TimedSwipe.TurnsBackPastHalf, next = QueueMove.Stay, previous = QueueMove.Stay)

  @Test
  fun aFlickShortOfHalfTheWidthMoves() =
    assertMoves(TimedSwipe.FlickShortOfHalf, next = QueueMove.Next, previous = QueueMove.Previous)

  private companion object {
    const val SLOP = 18f
    const val MIN_FLING_VELOCITY = 400f
  }
}
