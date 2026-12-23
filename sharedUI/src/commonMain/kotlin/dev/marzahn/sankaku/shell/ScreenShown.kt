package dev.marzahn.sankaku.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update

class ScreenShown {
  private val screens = MutableStateFlow(0)
  private val isShown: Flow<Boolean> = screens.map { it > 0 }.distinctUntilChanged()

  fun enter() = screens.update { it + 1 }

  fun leave() = screens.update { it - 1 }

  suspend fun await() {
    isShown.first { it }
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  suspend fun <T> restartUntilDone(work: suspend () -> T): T =
    isShown.transformLatest { if (it) emit(work()) }.first()

  @OptIn(ExperimentalCoroutinesApi::class)
  fun <T> steadyWhileShown(latest: StateFlow<T>, beforeShowing: suspend () -> Unit): Flow<T> =
    isShown.transformLatest { shown ->
      if (shown) {
        beforeShowing()
        emit(latest.value)
      } else {
        emitAll(latest)
      }
    }
}

@Composable
fun MarkShown(shown: ScreenShown) {
  DisposableEffect(shown) {
    shown.enter()
    onDispose { shown.leave() }
  }
}
