package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.marzahn.sankaku.ui.UserGestures
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge

@Stable
internal class WallClosing(
  private val undo: ClosedTabUndo,
  private val grid: LazyGridState,
  private val onInteract: () -> Unit,
) {
  private class ClosedFrom(val pending: ClosedTabUndo.Pending, val firstItem: Int, val offset: Int)

  private var closedFrom: ClosedFrom? = null
  private var passed by mutableStateOf(undo.pending.value)

  fun close(tab: TabState) = fromHere { undo.close(tab.id, Closing.OnQueuePage) }

  fun closeAll(ids: List<TabId>) = fromHere { undo.closeAll(ids, Closing.OnQueuePage) }

  fun clear(viewed: ClearViewed) = fromHere { viewed() }

  private fun fromHere(close: () -> Unit) {
    onInteract()
    val firstItem = grid.firstVisibleItemIndex
    val offset = grid.firstVisibleItemScrollOffset
    val before = undo.pending.value
    close()
    closedFrom = undo.pending.value?.takeIf { it != before }?.let { ClosedFrom(it, firstItem, offset) }
  }

  fun undo(pending: ClosedTabUndo.Pending) {
    undo.undo(pending.closed, pending.closing)
    closedFrom?.takeIf { it.pending == pending }?.let { grid.requestScrollToItem(it.firstItem, it.offset) }
  }

  fun endLine() {
    passed = undo.pending.value
  }

  fun onLine(pending: ClosedTabUndo.Pending?): ClosedTabUndo.Pending? =
    pending?.takeIf { it != passed && it.closing in CLOSED_ON_THE_PAGE }

  private companion object {
    val CLOSED_ON_THE_PAGE = setOf(Closing.OnQueuePage, Closing.Cleared)
  }
}

@Composable
internal fun rememberWallClosing(undo: ClosedTabUndo, grid: LazyGridState, onInteract: () -> Unit): WallClosing {
  val interact by rememberUpdatedState(onInteract)
  return remember(undo, grid) { WallClosing(undo, grid) { interact() } }
}

@Composable
internal fun WallUndoLine(undo: ClosedTabUndo, closing: WallClosing, grid: LazyGridState, gestures: UserGestures) {
  val latest by undo.pending.collectAsStateWithLifecycle()
  val pending = closing.onLine(latest) ?: return
  LaunchedEffect(pending) {
    merge(
      flow { emit(gestures.awaitNext()) },
      snapshotFlow { grid.isScrollInProgress }.filter { it }.map { },
    ).first()
    closing.endLine()
  }
  UndoRow(
    pending.closed,
    pending.closing,
    firstShow = { true },
    onUndo = { closing.undo(pending) },
    modifier = Modifier.padding(start = WALL_START, end = WALL_END, top = 4.dp),
  )
}
