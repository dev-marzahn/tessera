package dev.marzahn.sankaku

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class RunSuspendCatchingTest {
  @Test
  fun aCancelledCallEndsTheCoroutineBeforeItsFallback() = runTest {
    var fellBack = false
    val loading = launch(start = CoroutineStart.UNDISPATCHED) {
      runSuspendCatching { awaitCancellation() }.onFailure { fellBack = true }
    }

    loading.cancelAndJoin()

    assertFalse(fellBack)
  }

  @Test
  fun aFailedCallGivesItsFallback() = runTest {
    val size = runSuspendCatching<Long> { error("unreadable") }.getOrDefault(0)

    assertEquals(0, size)
  }
}
