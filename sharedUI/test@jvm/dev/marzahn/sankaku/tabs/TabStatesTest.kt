package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabContent
import dev.marzahn.sankaku.data.InMemoryTextFile
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("queue")
class TabStatesTest {
  private val tabs = TabsController(FileTabStateStore(InMemoryTextFile(null)))
  private val evicted = MutableSharedFlow<TabId>(extraBufferCapacity = 16)
  private val registry = SaveableStateRegistry(null) { true }

  private var shownState: MutableIntState? = null

  private fun ComposeUiTest.shell(mounted: () -> Boolean = { true }) = setContent {
    CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
      val open by tabs.tabs.collectAsState()
      val active by tabs.active.collectAsState()
      if (mounted()) {
        TabContent(shown = true, open, evicted) { holder ->
          open.first { it.id == active }.entryOwner("test")
          holder.SaveableStateProvider(active.value) { shownState = rememberSaveable { mutableIntStateOf(1) } }
        }
      }
    }
  }

  private fun ComposeUiTest.openShown(i: Int): TabId {
    runOnIdle { tabs.open(Route.Grid(listOf("t$i")), background = false) }
    waitForIdle()
    return tabs.activeTab.id
  }

  @Test
  fun theSavedStateKeepsOnlyTheOpenTabs() = runComposeUiTest {
    shell()
    val kept = tabs.activeTab.id.value
    val closed = (1..200).map { i ->
      val id = openShown(i)
      runOnIdle { tabs.close(id) }
      waitForIdle()
      id.value
    }
    val closedTogether = (201..210).map { openShown(it) }
    runOnIdle { tabs.closeAll(closedTogether) }
    waitForIdle()

    val keys = savedStrings(runOnIdle { registry.performSave() })
    assertEquals(emptyList(), (closed + closedTogether.map { it.value }).filter { it in keys })
    assertTrue(kept in keys)
    assertTrue(keys.size < 10, "saved ${keys.size} strings")
  }

  @Test
  fun aTabInTheBackgroundKeepsItsStateWhileOthersOpenAndClose() = runComposeUiTest {
    shell()
    val background = tabs.activeTab.id
    runOnIdle { shownState!!.intValue = 2 }
    (1..20).forEach { i ->
      val id = openShown(i)
      runOnIdle { tabs.activate(background) }
      waitForIdle()
      assertEquals(2, shownState!!.intValue)
      runOnIdle { tabs.close(id) }
      waitForIdle()
    }
    assertEquals(2, shownState!!.intValue)
  }

  @Test
  fun anEvictedTabDropsItsSaveableStateWhileStayingOpen() = runComposeUiTest {
    shell()
    val first = tabs.activeTab.id
    runOnIdle { shownState!!.intValue = 9 }
    openShown(1)
    runOnIdle { evicted.tryEmit(first) }
    waitForIdle()
    runOnIdle { tabs.activate(first) }
    waitForIdle()
    assertEquals(1, shownState!!.intValue)
  }

  @Test
  fun anEvictionWithNoActiveCollectorDropsSaveableStateOnRecompose() = runComposeUiTest {
    var mounted by mutableStateOf(true)
    shell { mounted }
    val firstTab = tabs.activeTab
    val first = firstTab.id
    runOnIdle { shownState!!.intValue = 9 }
    openShown(1)

    runOnIdle { mounted = false }
    waitForIdle()
    runOnIdle {
      firstTab.clear()
      evicted.tryEmit(first)
    }
    waitForIdle()

    runOnIdle { mounted = true }
    waitForIdle()
    runOnIdle { tabs.activate(first) }
    waitForIdle()
    assertEquals(1, shownState!!.intValue)
  }

  private fun savedStrings(value: Any?): Set<String> = when (value) {
    is String -> setOf(value)
    is Map<*, *> -> value.keys.flatMap { savedStrings(it) }.toSet() + value.values.flatMap { savedStrings(it) }
    is Iterable<*> -> value.flatMap { savedStrings(it) }.toSet()
    else -> emptySet()
  }
}
