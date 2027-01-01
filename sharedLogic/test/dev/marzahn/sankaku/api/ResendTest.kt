package dev.marzahn.sankaku.api

import dev.marzahn.sankaku.Fixtures
import dev.marzahn.sankaku.Harness
import dev.marzahn.sankaku.auth.InMemoryTokenStore
import dev.marzahn.sankaku.auth.StoredTokens
import dev.marzahn.sankaku.auth.TokenStore
import dev.marzahn.sankaku.json
import dev.marzahn.sankaku.limiter
import dev.marzahn.sankaku.storedTokens
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.client.request.get
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class ResendTest {
  private val sentAt = mutableListOf<Long>()

  private fun TestScope.harness(
    limiter: RateLimiter,
    store: TokenStore = InMemoryTokenStore(storedTokens()),
    handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
  ) = Harness(
    store = store,
    limiter = limiter,
    dispatcher = StandardTestDispatcher(testScheduler),
    timeSource = testScheduler.timeSource,
  ) { request ->
    sentAt += currentTime
    handler(request)
  }

  private fun TestScope.expiredTokenHarness(limiter: RateLimiter, onRefresh: suspend () -> Unit = {}) =
    harness(limiter) { request ->
      delay(ANSWER_MS)
      when {
        request.url.encodedPath == "/auth/token" -> {
          onRefresh()
          json(Fixtures.tokens())
        }
        request.headers[HttpHeaders.Authorization] == "Bearer new-access" -> json(Fixtures.USER_ME)
        else -> json("{}", HttpStatusCode.Unauthorized)
      }
    }

  @Test
  fun aCallSentAgainAfterA401TakesAnotherTurn() = runTest {
    val h = expiredTokenHarness(limiter(API_HOST to ONE_EVERY_10_S))
    h.session.restore()

    h.users.me()

    assertEquals(listOf("/users/me", "/auth/token", "/users/me"), h.requests.map { it.url.encodedPath })
    assertEquals(listOf(0L, 10_000L, 20_000L), sentAt)
  }

  @Test
  fun aCallSentAgainAfterA401WaitsOutAPauseAsLongAsItsTimeout() = runTest {
    val limiter = limiter()
    val h = expiredTokenHarness(limiter, onRefresh = { limiter.onRateLimited(API_HOST, retryAfter = null) })
    h.session.restore()

    h.users.me()

    assertEquals(listOf(0L, ANSWER_MS, 2 * ANSWER_MS + 30_000), sentAt)
  }

  @Test
  fun waitingForATurnCountsTowardsNeitherTheTimeoutNorTheLoggedTime() = runTest {
    val limiter = limiter()
    val h = expiredTokenHarness(limiter, onRefresh = { limiter.onRateLimited(API_HOST, retryAfter = "60") })
    h.session.restore()
    limiter.onRateLimited(API_HOST, retryAfter = "60")

    h.users.me()

    assertEquals(listOf(60_000L, 60_000 + ANSWER_MS, 120_000 + 2 * ANSWER_MS), sentAt)
    assertEquals(listOf(401, 200, 200), h.log.entries.value.map { it.status })
    assertEquals(List(3) { ANSWER_MS }, h.log.entries.value.map { it.durationMs })
  }

  @Test
  fun readingTheSavedTokenCountsTowardsNeitherTheTimeoutNorTheLoggedTime() = runTest {
    val slowEmptyStore = object : TokenStore by InMemoryTokenStore() {
      override suspend fun load(): StoredTokens? {
        delay(LONGER_THAN_THE_TIMEOUT_MS)
        return null
      }
    }
    val h = harness(limiter(), slowEmptyStore) {
      delay(ANSWER_MS)
      json(Fixtures.USER_ME)
    }

    h.users.me()

    assertEquals(listOf(ANSWER_MS), h.log.entries.value.map { it.durationMs })
  }

  @Test
  fun aCallSentOnceTakesOneTurn() = runTest {
    val h = harness(limiter(API_HOST to ONE_EVERY_10_S)) { json(Fixtures.USER_ME) }
    h.session.restore()

    repeat(3) { h.users.me() }

    assertEquals(listOf(0L, 10_000L, 20_000L), sentAt)
  }

  @Test
  fun aCallThatWaitedThroughASignOutCarriesNoToken() = runTest {
    val limiter = limiter()
    val h = harness(limiter) { json(Fixtures.USER_ME) }
    h.session.restore()
    limiter.onRateLimited(API_HOST, retryAfter = "5")

    val waiting = launch { h.users.me() }
    runCurrent()
    h.session.signOut()
    waiting.join()

    assertEquals(listOf(5_000L), sentAt)
    assertNull(h.requests.single().headers[HttpHeaders.Authorization])
  }

  @Test
  fun eachTryOfAnImageConnectionTakesATurn() = runTest {
    val h = harness(limiter("s.sankakucomplex.com" to ONE_EVERY_10_S)) { request ->
      if (sentAt.size <= IMAGE_CONNECT_RETRIES) throw ConnectTimeoutException(request.url.toString(), null)
      respond(byteArrayOf(1))
    }

    h.mainClient.get("https://s.sankakucomplex.com/o/x.png?e=1")

    assertEquals(List(IMAGE_CONNECT_RETRIES + 1) { it * 10_000L }, sentAt)
  }

  @Test
  fun anImageConnectionTriedAgainWaitsOutAPause() = runTest {
    val limiter = limiter()
    val h = harness(limiter) {
      if (sentAt.size == 1) {
        limiter.onRateLimited("v.sankakucomplex.com", retryAfter = null)
        throw IOException("connection reset")
      }
      respond(byteArrayOf(1))
    }

    h.mainClient.get("https://v.sankakucomplex.com/data/x.jpg?e=1")

    assertEquals(listOf(0L, 30_000L), sentAt)
  }

  @Test
  fun anImageThatConnectsOnTheNextTryNeverCountsAsOffline() = runTest {
    val h = harness(limiter()) {
      if (sentAt.size == 1) throw IOException("connection reset")
      respond(byteArrayOf(1))
    }

    h.mainClient.get("https://s.sankakucomplex.com/o/x.png?e=1")

    assertEquals(2, sentAt.size)
    assertFalse(h.connectivity.connectionFailedSinceRetry)
  }

  private companion object {
    const val ANSWER_MS = 200L
    const val LONGER_THAN_THE_TIMEOUT_MS = 40_000L
    val ONE_EVERY_10_S = RateLimiter.Limit(perSecond = 0.1, burst = 1)
  }
}
