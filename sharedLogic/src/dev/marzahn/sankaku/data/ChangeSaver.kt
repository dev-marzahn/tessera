package dev.marzahn.sankaku.data

import dev.marzahn.sankaku.bestEffort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration

internal interface ChangeSaver : WaitingSave {
  fun start(load: () -> Unit = {})

  fun changed()

  fun skipDelay()
}

internal fun changeSaver(scope: CoroutineScope?, delay: Duration, writeLatest: () -> Unit): ChangeSaver =
  if (scope == null) ImmediateSaver(writeLatest) else DelayedSaver(scope, delay, writeLatest)

private class ImmediateSaver(private val writeLatest: () -> Unit) : ChangeSaver {
  override fun start(load: () -> Unit) = load()

  override fun changed() = bestEffort(writeLatest)

  override fun skipDelay() = Unit

  override suspend fun saveNow() = Unit
}

private class DelayedSaver(
  private val scope: CoroutineScope,
  delay: Duration,
  writeLatest: () -> Unit,
) : ChangeSaver {
  private val changes = MutableStateFlow(0L)

  private val delayed = DelayedSave(changes, delay) { writeLatest() }

  override fun start(load: () -> Unit) {
    scope.launch {
      load()
      delayed.keepSaving()
    }
  }

  override fun changed() = changes.update { it + 1 }

  override fun skipDelay() {
    scope.launch { saveNow() }
  }

  override suspend fun saveNow() = delayed.saveNow()
}
