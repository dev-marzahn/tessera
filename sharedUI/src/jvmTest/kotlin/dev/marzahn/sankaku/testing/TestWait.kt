package dev.marzahn.sankaku.testing

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi

internal const val DEFAULT_WAIT_TIMEOUT_MS = 1_000L
internal const val OFF_THREAD_WAIT_TIMEOUT_MS = 5_000L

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
