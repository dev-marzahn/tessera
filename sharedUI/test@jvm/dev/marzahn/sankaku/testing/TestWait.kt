package dev.marzahn.sankaku.testing

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import java.lang.ref.WeakReference
import kotlinx.coroutines.test.TestDispatcher

internal const val DEFAULT_WAIT_TIMEOUT_MS = 1_000L
internal const val OFF_THREAD_WAIT_TIMEOUT_MS = 5_000L
private const val SETTLE_PASSES = 3
private const val GC_ROUNDS = 50

@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.awaitUntil(
  timeoutMillis: Long = DEFAULT_WAIT_TIMEOUT_MS,
  conditionDescription: String? = null,
  condition: () -> Boolean,
) {
  waitUntil(
    conditionDescription = conditionDescription,
    timeoutMillis = timeoutMillis,
    condition = condition,
  )
}

@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.settleWith(dispatcher: TestDispatcher) {
  repeat(SETTLE_PASSES) {
    waitForIdle()
    dispatcher.scheduler.runCurrent()
  }
  waitForIdle()
}

internal fun awaitRetainedCount(refs: Iterable<WeakReference<*>>): Int {
  repeat(GC_ROUNDS) { _ ->
    System.gc()
    if (refs.all { it.get() == null }) return 0
  }
  return refs.count { it.get() != null }
}
