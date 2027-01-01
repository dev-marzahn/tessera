package dev.marzahn.sankaku.tabs

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.LayoutDirection
import dev.marzahn.sankaku.ui.SwipePath
import dev.marzahn.sankaku.ui.forEachMove

internal class QueueSwipeTrack(
  private val downX: Float,
  downMillis: Long,
  slop: Float,
  private val ways: SwipeWays,
  layoutDirection: LayoutDirection,
) {
  private val towardsEnd = if (layoutDirection == LayoutDirection.Ltr) 1f else -1f
  private val velocity = VelocityTracker().apply { addPosition(downMillis, Offset(downX, 0f)) }
  private val path = SwipePath(slop).apply { startAt(downX) }

  var dx = 0f
    private set

  val travelled: Float get() = ways.within(dx * towardsEnd)

  fun follow(finger: PointerInputChange, windowX: (Offset) -> Float) = finger.forEachMove { atMillis, position ->
    val fingerX = windowX(position)
    velocity.addPosition(atMillis, Offset(fingerX, 0f))
    path.moveTo(fingerX)
    dx = fingerX - downX
  }

  fun releaseVelocity(): Float = ways.within(path.release(velocity.calculateVelocity().x) * towardsEnd)
}
