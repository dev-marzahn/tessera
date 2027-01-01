package dev.marzahn.sankaku.features.grid

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange

internal enum class BarSpotTaker { Nobody, Bar, Stats }

internal fun barSpotTaker(closing: Boolean, barDocked: Boolean, barDragging: Boolean): BarSpotTaker = when {
  closing -> BarSpotTaker.Nobody
  !barDocked || barDragging -> BarSpotTaker.Bar
  else -> BarSpotTaker.Stats
}

internal interface ViewerDrag {
  fun start(at: Offset)

  fun dragBy(dy: Float)

  fun stop(velocity: Float)
}

internal class SheetDrag(private val sheet: ViewerSheetState, private val onMoved: () -> Unit) : ViewerDrag {
  override fun start(at: Offset) = Unit

  override fun dragBy(dy: Float) {
    moveBy(dy)
  }

  fun moveBy(dy: Float): Float = sheet.dragBy(dy).also { if (it != 0f) onMoved() }

  override fun stop(velocity: Float) {
    sheet.settle(velocity)
  }
}

internal class PictureDrag(
  private val sheet: SheetDrag,
  private val dismiss: CardDismiss,
  private val closes: (dy: Float, fromSeekRow: Boolean) -> Boolean,
  private val onSeekRow: (Offset) -> Boolean,
  private val onLifting: () -> Unit,
  private val letGo: (velocity: Float) -> Unit,
) : ViewerDrag {
  private var dismissing: Boolean? = null
  private var fromSeekRow = false

  override fun start(at: Offset) {
    dismissing = null
    fromSeekRow = onSeekRow(at)
  }

  override fun dragBy(dy: Float) {
    if (dismissing ?: closes(dy, fromSeekRow).also { dismissing = it }) {
      dismiss.dragBy(dy)
    } else if (sheet.moveBy(dy) < 0f) {
      onLifting()
    }
  }

  override fun stop(velocity: Float) {
    when {
      dismissing != true -> sheet.stop(velocity)
      dismiss.letGo() -> letGo(velocity)
    }
    dismissing = null
  }
}

internal fun Modifier.holdsTouches(): Modifier = pointerInput(Unit) {}

internal fun Modifier.dragsNeverTapDuringAClose(viewer: ViewerOnScreen): Modifier =
  if (!viewer.overTouchGrid) this else pointerInput(viewer) {
    awaitEachGesture {
      val pressed = awaitPointerEvent(PointerEventPass.Initial).changes
      when {
        viewer.current.atFullSize -> keepDragsFromTheGrid(pressed)
        viewer.cards.any { !it.landed } -> cancelTapsThatBecomeDrags(pressed)
      }
    }
  }

private suspend fun AwaitPointerEventScope.keepDragsFromTheGrid(pressed: List<PointerInputChange>) =
  followDrags(pressed, PointerEventPass.Initial) { change, _ -> change.consume() }

private suspend fun AwaitPointerEventScope.cancelTapsThatBecomeDrags(pressed: List<PointerInputChange>) =
  followDrags(pressed, PointerEventPass.Final) { change, passesSlop -> if (passesSlop) change.consume() }

private suspend fun AwaitPointerEventScope.followDrags(
  pressed: List<PointerInputChange>,
  pass: PointerEventPass,
  onDrag: (change: PointerInputChange, passesSlop: Boolean) -> Unit,
) {
  val pressedAt = pressed.associateTo(mutableMapOf()) { it.id to it.position }
  val dragging = mutableSetOf<PointerId>()
  do {
    val changes = awaitPointerEvent(pass).changes
    changes.forEach {
      val moved = (it.position - pressedAt.getOrPut(it.id) { it.position }).getDistance()
      val passesSlop = moved >= viewConfiguration.touchSlop && dragging.add(it.id)
      if (it.id in dragging) onDrag(it, passesSlop)
    }
  } while (changes.any { it.pressed })
}

internal suspend fun PointerInputScope.handOnBarDrags(
  dragAt: (Offset) -> ViewerDrag?,
  onDragging: (Boolean) -> Unit,
) = awaitEachGesture {
  val down = awaitFirstDown(requireUnconsumed = false)
  val drag = dragAt(down.position) ?: return@awaitEachGesture
  val velocity = VelocityTracker().apply { addPointerInputChange(down) }
  var pastSlop = 0f
  val first = awaitVerticalTouchSlopOrCancellation(down.id) { change, over ->
    change.consume()
    pastSlop = over
  } ?: return@awaitEachGesture
  var pointer: PointerId = first.id
  fun follow(change: PointerInputChange) {
    pointer = change.id
    velocity.addPointerInputChange(change)
    drag.dragBy(change.positionChange().y)
    change.consume()
  }
  var lifted = false
  drag.start(down.position)
  onDragging(true)
  try {
    velocity.addPointerInputChange(first)
    drag.dragBy(pastSlop)
    lifted = verticalDrag(first.id, ::follow)
    if (lifted) currentEvent.changes.firstOrNull { it.id == pointer }?.let(::follow)
  } finally {
    drag.stop(if (lifted) velocity.calculateVelocity().y else 0f)
    onDragging(false)
  }
}
