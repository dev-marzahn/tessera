package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.marzahn.sankaku.platformGestureExclusion
import kotlin.math.roundToInt

@Composable
internal fun TabScrubber(
  list: LazyListState,
  rowCount: Int,
  rowHeight: Dp,
  label: (item: Int) -> String,
  modifier: Modifier = Modifier,
) {
  val rowPx = with(LocalDensity.current) { rowHeight.toPx() }
  val rows = rememberUpdatedState(rowCount)
  val scrubbed = remember(list, rowPx) { ScrubbedRows(list, rowPx, rows::value) }
  Scrubber(scrubbed, modifier) { fraction ->
    Box(
      Modifier
        .height(BUBBLE_HEIGHT)
        .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(BUBBLE_HEIGHT / 2))
        .padding(horizontal = 14.dp),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        label(scrubbed.rowAt(fraction)),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
      )
    }
  }
}

private class ScrubbedRows(
  private val list: LazyListState,
  private val rowPx: Float,
  private val rowCount: () -> Int,
) : Scrubbed {
  private val perScreen by derivedStateOf {
    (list.layoutInfo.viewportSize.height / rowPx).toInt().coerceAtLeast(1)
  }
  private val items by derivedStateOf { list.layoutInfo.totalItemsCount.coerceAtLeast(1) }

  override val isLong by derivedStateOf { rowCount() > perScreen * SCREENS }

  override val fraction by derivedStateOf {
    val first = list.firstVisibleItemIndex + list.firstVisibleItemScrollOffset / rowPx
    (first / (items - perScreen).coerceAtLeast(1)).coerceIn(0f, 1f)
  }

  fun rowAt(fraction: Float): Int = (fraction * (items - 1)).roundToInt()

  override fun scrollTo(fraction: Float) {
    val above = (fraction * (perScreen - 1)).roundToInt()
    list.requestScrollToItem((rowAt(fraction) - above).coerceIn(0, items - 1))
  }
}

@Stable
internal class ScrubberHeight {
  var px by mutableIntStateOf(0)
    private set

  val measured: Modifier = Modifier.onSizeChanged { px = it.height }
}

@Composable
internal fun Scrubber(
  scrubbed: Scrubbed,
  modifier: Modifier = Modifier,
  height: ScrubberHeight = remember { ScrubberHeight() },
  onDragStart: () -> Unit = {},
  bubble: @Composable (fraction: Float) -> Unit,
) {
  val thumbPx = with(LocalDensity.current) { THUMB_HEIGHT.toPx() }
  val content by rememberUpdatedState(scrubbed)
  val dragStarted by rememberUpdatedState(onDragStart)
  var dragged by remember { mutableStateOf<Float?>(null) }
  Box(modifier.then(height.measured)) {
    if (!scrubbed.isLong || height.px == 0) return@Box
    val room = (height.px - thumbPx).coerceAtLeast(1f)
    val top = dragged ?: (scrubbed.fraction * room)
    if (dragged != null) {
      Box(Modifier.align(endCentredOn(top + thumbPx / 2)).padding(end = SCRUBBER_WIDTH + 12.dp)) { bubble(top / room) }
    }
    scrubbed.mark?.let { mark ->
      Box(
        Modifier
          .align(Alignment.TopEnd)
          .offset { IntOffset(0, (mark * room + (thumbPx - MARK_HEIGHT.toPx()) / 2).roundToInt()) }
          .size(width = MARK_WIDTH, height = MARK_HEIGHT)
          .background(MaterialTheme.colorScheme.onSurface)
          .testTag(SCRUBBER_MARK_TAG),
      )
    }
    Box(
      Modifier
        .align(Alignment.TopEnd)
        .offset { IntOffset(0, top.roundToInt()) }
        .size(width = SCRUBBER_WIDTH, height = THUMB_HEIGHT)
        .testTag(SCRUBBER_TAG)
        .platformGestureExclusion()
        .pointerInput(room) {
          detectVerticalDragGestures(
            onDragStart = {
              dragged = content.fraction * room
              dragStarted()
            },
            onDragEnd = { dragged = null },
            onDragCancel = { dragged = null },
            onVerticalDrag = { change, dy ->
              change.consume()
              val now = ((dragged ?: 0f) + dy).coerceIn(0f, room)
              dragged = now
              content.scrollTo(now / room)
            },
          )
        },
      contentAlignment = Alignment.CenterEnd,
    ) {
      Box(
        Modifier
          .padding(end = 2.dp)
          .width(if (dragged != null) 8.dp else 6.dp)
          .height(THUMB_HEIGHT)
          .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp)),
      )
    }
  }
}

private fun endCentredOn(y: Float) = Alignment { size, space, _ ->
  val lowest = (space.height - size.height).coerceAtLeast(0)
  IntOffset(space.width - size.width, (y - size.height / 2f).roundToInt().coerceIn(0, lowest))
}

internal const val SCRUBBER_TAG = "tab-scrubber"
internal const val SCRUBBER_MARK_TAG = "tab-scrubber-mark"

private val THUMB_HEIGHT = 48.dp
private val MARK_WIDTH = 14.dp
private val MARK_HEIGHT = 2.dp

internal val SCRUBBER_WIDTH = 24.dp
private val BUBBLE_HEIGHT = 44.dp

internal const val SCREENS = 2
