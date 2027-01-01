package dev.marzahn.sankaku.ui

import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.LayoutDirection

internal class SwipePath(private val slop: Float) {
  private var at = 0f
  private var leftmost = Float.POSITIVE_INFINITY
  private var rightmost = Float.NEGATIVE_INFINITY

  fun startAt(fingerX: Float) {
    forget()
    moveTo(fingerX)
  }

  fun moveTo(fingerX: Float) {
    at = fingerX
    leftmost = minOf(leftmost, fingerX)
    rightmost = maxOf(rightmost, fingerX)
  }

  fun forget() {
    leftmost = Float.POSITIVE_INFINITY
    rightmost = Float.NEGATIVE_INFINITY
  }

  fun release(fingerVelocity: Float): Float {
    val movedRight = at - leftmost > slop
    val movedLeft = rightmost - at > slop
    forget()
    return when {
      movedLeft && !movedRight -> fingerVelocity.coerceAtMost(0f)
      movedRight && !movedLeft -> fingerVelocity.coerceAtLeast(0f)
      else -> fingerVelocity
    }
  }

  fun releasePager(pagerVelocity: Float, layoutDirection: LayoutDirection): Float {
    val fingerSign = if (layoutDirection == LayoutDirection.Ltr) -1f else 1f
    return release(pagerVelocity * fingerSign) * fingerSign
  }
}

internal inline fun PointerInputChange.forEachMove(move: (atMillis: Long, position: Offset) -> Unit) {
  historical.forEach { move(it.uptimeMillis, it.position) }
  move(uptimeMillis, position)
}

internal fun Modifier.trackSwipes(path: SwipePath): Modifier = pointerInput(path) {
  awaitEachGesture {
    var finger: PointerInputChange? = awaitDraggingDown(path)
    while (finger != null) finger = followUntilLifted(finger, path)
  }
}

private suspend fun AwaitPointerEventScope.awaitDraggingDown(path: SwipePath): PointerInputChange {
  var down: PointerInputChange? = null
  while (down == null) {
    val event = awaitPointerEvent(PointerEventPass.Initial)
    down = event.changes.firstOrNull { it.type != PointerType.Mouse && it.changedToDownIgnoreConsumed() }
    if (event.type == PointerEventType.Scroll || event.type == PointerEventType.PanStart) path.forget()
  }
  return down
}

private suspend fun AwaitPointerEventScope.followUntilLifted(
  down: PointerInputChange,
  path: SwipePath,
): PointerInputChange? {
  path.startAt(down.position.x)
  while (true) {
    val touches = awaitPointerEvent(PointerEventPass.Initial).changes
    val finger = touches.firstOrNull { it.id == down.id } ?: return null
    finger.forEachMove { _, position -> path.moveTo(position.x) }
    if (!finger.pressed) return touches.firstOrNull { it.pressed }
  }
}

internal class SwipeFling(
  val path: SwipePath,
  private val snap: TargetedFlingBehavior,
  private val layoutDirection: LayoutDirection,
) : TargetedFlingBehavior {
  override suspend fun ScrollScope.performFling(
    initialVelocity: Float,
    onRemainingDistanceUpdated: (Float) -> Unit,
  ): Float = with(snap) {
    performFling(path.releasePager(initialVelocity, layoutDirection), onRemainingDistanceUpdated)
  }
}

@Composable
internal fun rememberSwipeFling(pager: PagerState): SwipeFling {
  val slop = LocalViewConfiguration.current.touchSlop
  val path = remember(slop) { SwipePath(slop) }
  val snap = PagerDefaults.flingBehavior(pager)
  val layoutDirection = LocalLayoutDirection.current
  return remember(path, snap, layoutDirection) { SwipeFling(path, snap, layoutDirection) }
}
