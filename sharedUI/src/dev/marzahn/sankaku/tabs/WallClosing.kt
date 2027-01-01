package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
internal class WallClosing(private val undo: ClosedTabUndo, private val scroll: WallScroll) {
  private class ClosedFrom(val closed: ClosedTab, val firstItem: Int, val offset: Int)

  private var closedFrom: ClosedFrom? = null
  private var passed by mutableStateOf(undo.pending.value)

  fun close(tab: TabState) {
    val firstItem = scroll.grid.firstVisibleItemIndex
    val offset = scroll.grid.firstVisibleItemScrollOffset
    closedFrom = undo.close(tab.id, Closing.OnQueuePage)?.let { ClosedFrom(it, firstItem, offset) }
  }

  fun undo(closed: ClosedTab) {
    undo.undo(closed, Closing.OnQueuePage)
    closedFrom?.takeIf { it.closed == closed }?.let { scroll.grid.requestScrollToItem(it.firstItem, it.offset) }
  }

  fun endLine() {
    passed = undo.pending.value
  }

  fun onLine(pending: ClosedTabUndo.Pending?): ClosedTab? =
    pending?.takeIf { it != passed && it.closing == Closing.OnQueuePage }?.closed
}

@Composable
internal fun WallUndoLine(undo: ClosedTabUndo, closing: WallClosing, scroll: WallScroll, gestures: UserGestures) {
  val pending by undo.pending.collectAsStateWithLifecycle()
  val closed = closing.onLine(pending) ?: return
  LaunchedEffect(closed) {
    merge(
      flow { emit(gestures.awaitNext()) },
      snapshotFlow { scroll.grid.isScrollInProgress }.filter { it }.map { },
    ).first()
    closing.endLine()
  }
  UndoRow(
    closed,
    firstShow = { true },
    onUndo = { closing.undo(closed) },
    modifier = Modifier.padding(start = WALL_START, end = WALL_END, top = 4.dp),
  )
}
