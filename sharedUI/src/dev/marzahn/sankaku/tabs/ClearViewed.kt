package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.ui.Message
import dev.marzahn.sankaku.ui.Messages

data class ClearViewedStatus(val count: Int, val suggested: Boolean)

class ClearViewed(
  private val controller: TabsController,
  private val seen: SeenStore,
  private val undo: ClearedUndo,
) {
  fun status(): ClearViewedStatus? = if (seen.known.value) {
    ClearViewedStatus(controller.viewedKeptPosts(seen).size, controller.everyKeptPostViewed(seen))
  } else {
    null
  }

  @Composable
  fun liveStatus(): ClearViewedStatus? {
    seen.revision.collectAsStateWithLifecycle().value
    return status()
  }

  operator fun invoke(): Int {
    val cleared = if (seen.known.value) controller.clearViewed(seen) else null
    cleared?.let(undo::offer)
    return cleared?.size ?: 0
  }
}

fun interface ClearedUndo {
  fun offer(cleared: ClosedTab)
}

class ClearedUndoOnTopLine(private val undo: ClosedTabUndo, private val messages: Messages) : ClearedUndo {
  override fun offer(cleared: ClosedTab) =
    messages.show(
      Message("Cleared ${cleared.size}", actionLabel = "Undo", short = true) { undo.undo(cleared, Closing.Cleared) },
    )
}

internal fun clearViewedLabel(count: Int) = "Clear viewed, ${keptPosts(count)}"
