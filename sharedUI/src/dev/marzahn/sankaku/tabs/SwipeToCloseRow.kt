package dev.marzahn.sankaku.tabs

import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.google.fonts.icons.close
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun SwipeToCloseRow(
  closable: Boolean,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  val closeTab by rememberUpdatedState(onClose)
  val flingVelocity = with(LocalDensity.current) { SWIPE_FLING_VELOCITY.toPx() }
  val scope = rememberCoroutineScope()
  var width by remember { mutableIntStateOf(0) }
  var offset by remember { mutableFloatStateOf(0f) }
  var settle by remember { mutableStateOf<Job?>(null) }
  val revealed by remember { derivedStateOf { offset < 0f } }
  val dragState = rememberDraggableState { delta ->
    if (closable && width > 0) offset = (offset + delta).coerceIn(-width.toFloat(), 0f)
  }
  Box(
    modifier
      .onSizeChanged { width = it.width }
      .draggable(
        state = dragState,
        orientation = Orientation.Horizontal,
        onDragStarted = { settle?.cancel() },
        onDragStopped = { velocity ->
          if (!closable) return@draggable
          if (width > 0 && (-offset >= width / 2f || velocity <= -flingVelocity)) {
            closeTab()
          } else if (offset != 0f) {
            settle = scope.launch { animate(offset, 0f) { value, _ -> offset = value } }
          }
        },
      ),
  ) {
    if (revealed) {
      val colors = MaterialTheme.colorScheme
      Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
        Box(
          Modifier.fillMaxHeight().width(SWIPE_ACTION_WIDTH).background(colors.error),
          contentAlignment = Alignment.Center,
        ) {
          Icon(close, contentDescription = null, tint = colors.onError)
        }
      }
    }
    Box(Modifier.offset { IntOffset(offset.roundToInt(), 0) }) {
      content()
    }
  }
}

private val SWIPE_ACTION_WIDTH = 72.dp
private val SWIPE_FLING_VELOCITY = 125.dp
