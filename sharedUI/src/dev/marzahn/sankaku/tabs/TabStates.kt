package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReusableContent
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

internal class TabStates(
  private val savedStates: MutableMap<Any, Map<String, List<Any?>>> = mutableMapOf(),
) : SaveableStateHolder {
  private val registries = mutableMapOf<Any, SaveableStateRegistry>()

  @Composable
  override fun SaveableStateProvider(key: Any, content: @Composable () -> Unit) {
    ReusableContent(key) { ProvideState(key, content) }
  }

  @Composable
  fun ProvideSharedState(key: Any, content: @Composable () -> Unit) {
    ProvideState(key, content)
  }

  @Composable
  private fun ProvideState(key: Any, content: @Composable () -> Unit) {
    val parent = LocalSaveableStateRegistry.current
    val registry = remember(key, parent) {
      SaveableStateRegistry(savedStates[key]) { parent?.canBeSaved(it) ?: true }
    }
    CompositionLocalProvider(LocalSaveableStateRegistry provides registry, content = content)
    DisposableEffect(key, registry) {
      registries[key] = registry
      onDispose {
        if (registries[key] === registry) {
          registries.remove(key)
          val saved = registry.performSave()
          if (saved.isEmpty()) savedStates.remove(key) else savedStates[key] = saved
        }
      }
    }
  }

  override fun removeState(key: Any) {
    registries.remove(key)
    savedStates.remove(key)
  }

  fun keepOnly(open: List<TabState>) {
    if (savedStates.isEmpty()) return
    val gone = HashSet(savedStates.keys)
    for (tab in open) {
      if (tab.hasShownState && gone.remove(tab.id.value) && gone.isEmpty()) return
    }
    gone.forEach(::removeState)
  }

  private fun saveAll(): Map<Any, Map<String, List<Any?>>> {
    val all = savedStates.toMutableMap()
    for ((key, registry) in registries) {
      val saved = registry.performSave()
      if (saved.isEmpty()) all.remove(key) else all[key] = saved
    }
    return all
  }

  companion object {
    val Saver: Saver<TabStates, *> = Saver(
      save = { it.saveAll() },
      restore = { TabStates(it.toMutableMap()) },
    )
  }
}

@Composable
internal fun rememberTabStates(open: List<TabState>, evicted: Flow<TabId> = emptyFlow()): TabStates {
  val states = rememberSaveable(saver = TabStates.Saver) { TabStates() }
  LaunchedEffect(evicted, states) { evicted.collect { states.removeState(it.value) } }
  SideEffect { states.keepOnly(open) }
  return states
}
