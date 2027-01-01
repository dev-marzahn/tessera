package dev.marzahn.sankaku.testing

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.TouchInjectionScope

internal const val PHONE_WIDTH = 412

internal class TimedMove(val atMillis: Long, val x: Float)

internal class TimedSwipe(val startX: Float, val moves: List<TimedMove>, val liftMillis: Long) {
  fun mirrored() = TimedSwipe(
    startX = PHONE_WIDTH - startX,
    moves = moves.map { TimedMove(it.atMillis, PHONE_WIDTH - it.x) },
    liftMillis = liftMillis,
  )

  companion object {
    val SlowsPastHalf = leftwards(3L to 270f, 5L to 170f, 6L to 70f, 10L to 69f, 15L to 68f, 18L to 67f)
    val SlowsShortOfHalf = leftwards(3L to 320f, 5L to 270f, 6L to 220f, 10L to 219f, 15L to 218f, 18L to 217f)
    val TurnsBackPastHalf = leftwards(16L to 250f, 32L to 130f, 48L to 50f, 64L to 65f, 80L to 95f, 96L to 130f)
    val FlickShortOfHalf = leftwards(16L to 340f, 32L to 305f, 48L to 270f)

    private fun leftwards(vararg moves: Pair<Long, Float>) = TimedSwipe(
      startX = 370f,
      moves = moves.map { (atMillis, x) -> TimedMove(atMillis, x) },
      liftMillis = moves.last().first + 8,
    )
  }
}

internal fun TouchInjectionScope.play(swipe: TimedSwipe) {
  down(Offset(swipe.startX, centerY))
  var now = 0L
  swipe.moves.forEach { move ->
    moveTo(Offset(move.x, centerY), delayMillis = move.atMillis - now)
    now = move.atMillis
  }
  advanceEventTime(swipe.liftMillis - now)
  up()
}
