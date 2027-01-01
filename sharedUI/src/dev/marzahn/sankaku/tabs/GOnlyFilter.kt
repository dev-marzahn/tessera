package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.mutableIntStateOf
import dev.marzahn.sankaku.queue.KeptPost
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

class GOnlyFilter(private val gOnly: StateFlow<Boolean>, private val posts: StateFlow<Map<String, KeptPost>>) {
  private val changes = mutableIntStateOf(0)

  @OptIn(ExperimentalCoroutinesApi::class)
  internal fun follow(background: TabsBackground) {
    val hidden = gOnly.flatMapLatest { on -> if (on) posts else flowOf(emptyMap()) }
    background.scope.launch(background.snapshotThread) { hidden.collect { changes.intValue++ } }
  }

  internal fun hiddenNow(): NotG? {
    changes.intValue
    return if (gOnly.value) NotG(posts.value) else null
  }

  companion object {
    val Off = GOnlyFilter(MutableStateFlow(false), MutableStateFlow(emptyMap()))
  }
}

internal data class NotG(private val posts: Map<String, KeptPost>) {
  operator fun contains(tab: TabState): Boolean = isAdult(tab.top) { posts[it.id]?.rating }
}
