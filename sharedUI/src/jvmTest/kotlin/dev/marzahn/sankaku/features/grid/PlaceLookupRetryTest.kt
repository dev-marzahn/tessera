package dev.marzahn.sankaku.features.grid

import androidx.lifecycle.viewModelScope
import dev.marzahn.sankaku.api.RateLimiter
import dev.marzahn.sankaku.auth.AuthSession
import dev.marzahn.sankaku.data.GridPlace
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.testing.mockEngine
import dev.marzahn.sankaku.testing.respondJson
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.io.IOException
import org.koin.core.parameter.parametersOf
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

@OptIn(ExperimentalCoroutinesApi::class)
class PlaceLookupRetryTest {
  private enum class Sankaku { Answers, Unreachable, RateLimits }

  private val dispatcher = StandardTestDispatcher()
  private var requests = 0
  private var sankaku = Sankaku.Answers

  private val fixture = TestKoin(
    dispatcher = dispatcher,
    overrides = { single { RateLimiter(dispatcher.scheduler.timeSource, limits = emptyMap()) } },
  ) {
    mockEngine(dispatcher) {
      requests++
      when (sankaku) {
        Sankaku.Answers -> respondJson(
          """{ "meta": { "next": null, "prev": null }, "data": [
            { "id": "saved", "md5": "m", "rating": "s", "status": "active", "file_type": "image/png" } ] }""",
        )
        Sankaku.Unreachable -> throw IOException("unreachable")
        Sankaku.RateLimits -> respondError(HttpStatusCode.TooManyRequests)
      }
    }
  }

  @BeforeTest
  fun start() {
    Dispatchers.setMain(dispatcher)
    fixture.start()
  }

  @AfterTest
  fun stop() {
    fixture.stop()
    Dispatchers.resetMain()
  }

  private fun lookingWhile(state: Sankaku, test: TestScope.(GridViewModel) -> Unit) = runTest(dispatcher) {
    sankaku = state
    fixture.get<AuthSession>().restore()
    val saved = GridPlace("saved", cursor = "page-2", page = 2)
    val grid = fixture.koin.get<GridViewModel> { parametersOf(listOf("smile"), saved) }
    grid.shown.enter()
    waitAMinute()
    assertIs<PlaceLookup.Unreachable>(grid.lookup.value)
    assertEquals(1, requests)
    sankaku = Sankaku.Answers
    test(grid)
    grid.viewModelScope.cancel()
  }

  private fun TestScope.waitAMinute() {
    runCurrent()
    advanceTimeBy(1.minutes)
    runCurrent()
  }

  @Test
  fun anOfflineLookupAsksAgainOnceTheConnectionIsBack() = lookingWhile(Sankaku.Unreachable) { grid ->
    assertTrue(grid.retryPlaceWhenBack())
    waitAMinute()

    assertIs<PlaceLookup.Found>(grid.lookup.value)
    assertEquals(2, requests)
    assertFalse(grid.retryPlaceWhenBack())
  }

  @Test
  fun aRateLimitedLookupAsksAgainOnlyOnRetry() = lookingWhile(Sankaku.RateLimits) { grid ->
    assertTrue(grid.retryPlaceWhenBack())
    waitAMinute()
    assertEquals(1, requests)

    grid.retryPlace()
    waitAMinute()
    assertIs<PlaceLookup.Found>(grid.lookup.value)
    assertEquals(2, requests)
  }
}
