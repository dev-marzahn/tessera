package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveable
import dev.marzahn.sankaku.TabContent
import dev.marzahn.sankaku.testing.CompositionWithoutUi
import dev.marzahn.sankaku.testing.runCompositionWithoutUi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ClosedTabStateTest {
  private val tabs = TabsController()
  private val evicted = MutableSharedFlow<TabId>(extraBufferCapacity = 1)
  private val registry = SaveableStateRegistry(null) { true }
  private lateinit var shownState: MutableIntState
  private var shownTab: TabId? = null

  @Composable
  private fun Tabs() {
    CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
      val open by tabs.tabs.collectAsState()
      val active by tabs.active.collectAsState()
      TabContent(shown = true, open, evicted) { states ->
        open.first { it.id == active }.entryOwner("screen")
        states.SaveableStateProvider(active.value) {
          shownState = rememberSaveable { mutableIntStateOf(0) }
          shownTab = active
        }
      }
    }
  }

  private fun CompositionWithoutUi.leaveATabWithState(): TabState {
    val left = tabs.activeTab
    change { shownState.intValue = 9 }
    change { tabs.openSource("other", shown = true) }
    assertTrue(left.id.value in savedTabs())
    return left
  }

  private fun CompositionWithoutUi.stateOnReturnTo(tab: TabState): Int {
    change { tabs.activate(tab.id) }
    assertEquals(tab.id, shownTab)
    return shownState.intValue
  }

  private fun savedTabs(): Set<Any?> =
    registry.performSave().values.flatten().filterIsInstance<Map<*, *>>().flatMap { it.keys }.toSet()

  @Test
  fun aClosedTabsStateIsNoLongerSaved() = runCompositionWithoutUi {
    setContent { Tabs() }
    val left = leaveATabWithState()

    change { tabs.close(left.id) }

    assertEquals(setOf<Any?>(tabs.activeTab.id.value), savedTabs())
  }

  @Test
  fun anEvictedTabComesBackWithoutItsState() = runCompositionWithoutUi {
    setContent { Tabs() }
    val left = leaveATabWithState()

    change { assertTrue(evicted.tryEmit(left.id)) }

    assertEquals(0, stateOnReturnTo(left))
  }

  @Test
  fun aTabWhoseEvictionWentUnheardComesBackWithoutItsState() = runCompositionWithoutUi {
    setContent { Tabs() }
    val left = leaveATabWithState()

    change { left.clear() }
    change { tabs.openSource("third") }

    assertEquals(0, stateOnReturnTo(left))
  }
}
