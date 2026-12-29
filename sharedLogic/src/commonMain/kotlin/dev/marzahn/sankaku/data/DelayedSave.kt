package dev.marzahn.sankaku.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration

class DelayedSave(
  private val changes: StateFlow<Long>,
  private val delay: Duration,
  private var saved: Long = changes.value,
  private val writeLatest: suspend () -> Unit,
) : WaitingSave {
  private val writing = Mutex()

  @OptIn(FlowPreview::class)
  suspend fun keepSaving() = changes.debounce(delay).collect { saveNow() }

  override suspend fun saveNow(): Unit = writing.withLock {
    val latest = changes.value
    if (latest == saved) return@withLock
    runCatching { writeLatest() }
      .onSuccess { saved = latest }
      .onFailure { if (it is CancellationException) throw it }
  }
}
