package dev.marzahn.sankaku.cli

import dev.marzahn.sankaku.api.ApiError
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNull

class CleanUpTest {
  @Test
  fun `cancelling during a clean-up stops the step instead of carrying on`() = runBlocking {
    var carriedOn = false
    val step = launch(start = CoroutineStart.UNDISPATCHED) {
      ignoringApiErrors { awaitCancellation() }
      carriedOn = true
    }

    step.cancelAndJoin()

    assertFalse(carriedOn)
  }

  @Test
  fun `a clean-up Sankaku refuses doesn't fail the step`() = runBlocking {
    assertNull(ignoringApiErrors { throw ApiError.Unauthorized() })
  }
}
