package dev.marzahn.sankaku.features.firstlaunch

import dev.marzahn.sankaku.api.RateLimiter
import dev.marzahn.sankaku.data.FirstLaunch
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.testing.mockEngine
import dev.marzahn.sankaku.testing.testTokens
import dev.marzahn.sankaku.update.UpdateCheck
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class LaunchStepTest {
  private val dispatcher = StandardTestDispatcher()
  private val hosts = mutableListOf<String>()
  private val fixture = TestKoin(
    tokens = testTokens(),
    dispatcher = dispatcher,
    overrides = { single { RateLimiter(limits = emptyMap()) } },
  ) {
    mockEngine(dispatcher) {
      hosts += it.url.host
      respondError(HttpStatusCode.NotFound)
    }
  }

  @AfterTest
  fun stop() = fixture.stop()

  @Test
  fun nothingComesBeforeTheFirstLaunchScreenAndACrashNoticeComesBeforeBrowsing() {
    assertEquals(LaunchStep.AskFirst, launchStep(accepted = false, crash = null, sample = false))
    assertEquals(LaunchStep.AskFirst, launchStep(accepted = false, crash = "report", sample = true))
    assertEquals(LaunchStep.ShowCrash("report"), launchStep(accepted = true, crash = "report", sample = false))
    assertEquals(LaunchStep.StartBrowsing, launchStep(accepted = true, crash = null, sample = false))
  }

  @Test
  fun whatStartsWithTheAppRequestsNothingUntilTheFirstLaunchScreenIsAccepted() = runTest(dispatcher) {
    fixture.start()
    fixture.get<UpdateCheck>()
    advanceTimeBy(5.seconds)
    runCurrent()
    assertEquals(emptyList(), hosts)

    fixture.get<FirstLaunch>().accept()
    runCurrent()
    assertEquals(listOf("api.github.com"), hosts)
  }
}
