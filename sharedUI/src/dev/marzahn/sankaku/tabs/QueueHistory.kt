package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.mutableIntStateOf
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.queue.TodayStore
import kotlinx.coroutines.launch

class QueueHistory(private val seen: SeenStore? = null, internal val today: TodayStore? = null) {
  private val seenRevision = mutableIntStateOf(0)

  internal fun followSeen(background: TabsBackground) {
    val store = seen ?: return
    background.scope.launch(background.snapshotThread) { store.revision.collect { seenRevision.intValue = it } }
  }

  internal fun viewed(tab: TabState): Boolean {
    seenRevision.intValue
    return if (seen == null) tab.later else tab.viewedSinceKept(seen)
  }
}
