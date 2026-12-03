package dev.marzahn.sankaku

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.navigationevent.NavigationEventInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import dev.marzahn.sankaku.shell.BackOverrides

class WindowBackInput : NavigationEventInput() {
  fun back() = dispatchOnBackCompleted()

  @Composable
  fun Window(goBack: () -> Unit, overrides: BackOverrides) {
    val dispatcher = LocalNavigationEventDispatcherOwner.current!!.navigationEventDispatcher
    DisposableEffect(dispatcher) {
      dispatcher.addInput(this@WindowBackInput)
      onDispose { dispatcher.removeInput(this@WindowBackInput) }
    }
    WindowBackHandler(enabled = true, goBack = goBack, overrides = overrides)
  }
}
