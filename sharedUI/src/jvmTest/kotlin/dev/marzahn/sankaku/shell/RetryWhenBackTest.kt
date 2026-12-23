package dev.marzahn.sankaku.shell

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalWindowInfo
import dev.marzahn.sankaku.net.ConnectivityState
import dev.marzahn.sankaku.net.NetworkWatcher
import dev.marzahn.sankaku.testing.FakeWindow
import dev.marzahn.sankaku.testing.composeWithoutUi
import dev.marzahn.sankaku.testing.loseConnection
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class RetryWhenBackTest {
  private var retries = 0

  @Test
  fun aShownScreenRetriesOnceWhenTheNetworkComesBack() = runTest {
    val connectivity = ConnectivityState().loseConnection()
    val watcher = NetworkWatcher(connectivity)
    val screen = composeWithoutUi { RetryWhenBack(connectivity) { retries++ } }
    val wifi = Any()

    screen.change { watcher.onDefaultNetwork(wifi, validated = false) }
    assertEquals(0, retries)

    screen.change { watcher.onDefaultNetwork(wifi, validated = true) }
    assertEquals(1, retries)
  }

  @Test
  fun aHiddenScreenRetriesOnceItIsShownAndNotAgain() = runTest {
    val connectivity = ConnectivityState()
    var shown by mutableStateOf(true)
    val tab = composeWithoutUi {
      val holder = rememberSaveableStateHolder()
      if (shown) holder.SaveableStateProvider("tab") { RetryWhenBack(connectivity) { retries++ } }
    }
    fun show(on: Boolean) = tab.change { shown = on }

    show(false)
    tab.change { connectivity.loseConnection().networkAvailable() }
    assertEquals(0, retries)

    show(true)
    assertEquals(1, retries)

    show(false)
    show(true)
    assertEquals(1, retries)
  }

  @Test
  fun focusingTheWindowRetriesOnlyAfterAFailedConnection() = runTest {
    val connectivity = ConnectivityState()
    val window = FakeWindow()
    val app = composeWithoutUi {
      CompositionLocalProvider(LocalWindowInfo provides window) {
        RetryOnWindowFocus(connectivity)
        RetryWhenBack(connectivity) { retries++ }
      }
    }
    fun leaveAndReturn() = listOf(false, true).forEach { app.change { window.isWindowFocused = it } }

    leaveAndReturn()
    assertEquals(0, retries)

    connectivity.loseConnection()
    leaveAndReturn()
    assertEquals(1, retries)

    leaveAndReturn()
    assertEquals(1, retries)
  }
}
