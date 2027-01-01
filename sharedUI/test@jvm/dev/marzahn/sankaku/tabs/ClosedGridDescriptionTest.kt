package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.testing.awaitRetainedCount
import dev.marzahn.sankaku.testing.runCompositionWithoutUi
import java.lang.ref.WeakReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class ClosedGridDescriptionTest {
  private class GridState(var contents: TabContents)

  private val tab = TabsController().activeTab
  private var shown by mutableStateOf(true)
  private var route by mutableStateOf(requireNotNull(tab.top))
  private lateinit var gridState: WeakReference<GridState>

  @Composable
  private fun Grid() {
    CompositionLocalProvider(LocalTabEntry provides remember { TabEntry(tab, CONTENT_KEY) }) {
      if (shown) {
        val state = remember { GridState(contentsOf(posts = 1)).also { gridState = WeakReference(it) } }
        DescribeTab(route) { state.contents }
      }
    }
  }

  @Test
  fun aClosedGridLeavesWhatItLastShowedAndIsNoLongerHeld() = runCompositionWithoutUi {
    setContent { Grid() }
    val lastShown = contentsOf(posts = 2)
    requireNotNull(gridState.get()).contents = lastShown

    change { shown = false }

    assertSame(lastShown, tab.topContents())
    assertEquals(0, awaitRetainedCount(listOf(gridState)), "the tab still holds the closed grid's state")
  }

  @Test
  fun aPoppedGridLeavesNoDescription() = runCompositionWithoutUi {
    setContent { Grid() }

    change {
      tab.clearEntry(CONTENT_KEY)
      shown = false
    }

    assertEquals(emptyList(), tab.allContents())
  }

  @Test
  fun aGridWhoseRouteChangedNoLongerDescribesTheOldOne() = runCompositionWithoutUi {
    setContent { Grid() }

    change { route = Route.Grid(listOf("elsewhere")) }

    assertNull(tab.topContents())
    assertEquals(1, tab.allContents().size)
  }

  private companion object {
    const val CONTENT_KEY = "grid"

    fun contentsOf(posts: Int) = TabContents(emptyList(), emptyList(), posts)
  }
}
