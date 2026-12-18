package dev.marzahn.sankaku.testing

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import kotlinx.coroutines.test.TestDispatcher

internal const val DEFAULT_WAIT_TIMEOUT_MS = 1_000L
internal const val OFF_THREAD_WAIT_TIMEOUT_MS = 5_000L
private const val SETTLE_PASSES = 3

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
