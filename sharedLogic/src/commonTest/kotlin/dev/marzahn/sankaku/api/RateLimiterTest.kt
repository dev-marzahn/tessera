package dev.marzahn.sankaku.api

import dev.marzahn.sankaku.FixedClock
import dev.marzahn.sankaku.Harness
import dev.marzahn.sankaku.json
import io.ktor.client.request.get
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class RateLimiterTest {
  private fun TestScope.limiter(vararg limits: Pair<String, RateLimiter.Limit>) =
    RateLimiter(testScheduler.timeSource, limits.toMap(), FixedClock)

  @Test
  fun requestsAboveTheRateWait() = runTest {
    val limiter = limiter("a" to RateLimiter.Limit(perSecond = 2.0, burst = 2))

    limiter.acquire("a")
    limiter.acquire("a")
    assertEquals(0, currentTime, "the burst passes at once")

    limiter.acquire("a")
    assertEquals(500, currentTime)
    limiter.acquire("a")
    assertEquals(1000, currentTime)
  }

  @Test
  fun retryAfterIsHeldBetweenOneSecondAndTenMinutes() = runTest {
    val limiter = limiter()

    assertEquals(1.seconds, limiter.parseRetryAfter("0"))
    assertEquals(1.seconds, limiter.parseRetryAfter("0.352"))
    assertEquals(1.seconds, limiter.parseRetryAfter("Thu, 29 Oct 2026 11:00:00 GMT"))
    assertEquals(10.minutes, limiter.parseRetryAfter("86400"))
    assertEquals(10.minutes, limiter.parseRetryAfter("9".repeat(400)))
    assertEquals(10.minutes, limiter.parseRetryAfter("Thu, 29 Oct 2099 12:00:00 GMT"))
  }

  @Test
  fun aShorterLaterPauseKeepsTheRunningOne() = runTest {
    val limiter = limiter()

    limiter.onRateLimited("a", "5")
    limiter.onRateLimited("a", "1")
    limiter.acquire("a")
    assertEquals(5000, currentTime)

    limiter.onRateLimited("a", "1")
    limiter.onRateLimited("a", "3")
    limiter.acquire("a")
    assertEquals(8000, currentTime)
  }

  @Test
  fun a429ResponsePausesItsHost() = runTest {
    val limiter = limiter()
    var first = true
    val h = Harness(limiter = limiter) {
      if (first) {
        first = false
        respond("", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "3"))
      } else {
        json("{}")
      }
    }

    h.mainClient.get("https://v.sankakucomplex.com/data/x.jpg?e=1")
    val before = currentTime
    limiter.acquire("v.sankakucomplex.com")

    assertEquals(3000, currentTime - before)
  }
}
