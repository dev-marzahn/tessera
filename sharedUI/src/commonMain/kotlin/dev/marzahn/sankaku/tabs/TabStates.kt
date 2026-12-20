package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

internal class TabStates(
  private val holder: SaveableStateHolder,
  private val given: MutableSet<String>,
) : SaveableStateHolder {
  @Composable
  override fun SaveableStateProvider(key: Any, content: @Composable () -> Unit) {
    holder.SaveableStateProvider(key, content)
    SideEffect { if (key is String) given += key }
  }

  override fun removeState(key: Any) {
    given.remove(key)
    holder.removeState(key)
  }

  fun keepOnly(open: List<TabState>) {
    if (given.isEmpty()) return
    val gone = HashSet(given)
    for (tab in open) {
      if (tab.hasShownState && gone.remove(tab.id.value) && gone.isEmpty()) return
    }
    gone.forEach(::removeState)
  }
}

@Composable
internal fun rememberTabStates(open: List<TabState>, evicted: Flow<TabId> = emptyFlow()): SaveableStateHolder {
  val holder = rememberSaveableStateHolder()
  val given = rememberSaveable(saver = listSaver<MutableSet<String>, String>({ it.toList() }, { it.toMutableSet() })) {
    mutableSetOf()
  }
  val states = remember(holder, given) { TabStates(holder, given) }
  LaunchedEffect(evicted, states) { evicted.collect { states.removeState(it.value) } }
  SideEffect { states.keepOnly(open) }
  return states
}
