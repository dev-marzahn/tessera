package dev.marzahn.sankaku.di

import dev.marzahn.sankaku.testing.TestKoin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import org.koin.core.context.stopKoin
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SharedModuleScopeCloseTest {
  private val fixture = TestKoin()

  @AfterTest
  fun stop() = fixture.stop()

  @Test
  fun stopKoinCancelsSharedModuleCoroutineScope() {
    fixture.start()
    val scope = fixture.get<CoroutineScope>()
    val job = scope.coroutineContext.job
    val child = scope.launch { awaitCancellation() }

    assertTrue(job.isActive)
    assertTrue(child.isActive)

    stopKoin()

    assertFalse(job.isActive)
    assertTrue(job.isCancelled)
    assertFalse(child.isActive)
    assertTrue(child.isCancelled)
  }
}
