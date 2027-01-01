package dev.marzahn.sankaku.testing

import dev.marzahn.sankaku.api.RateLimiter
import dev.marzahn.sankaku.api.createAuthClient
import dev.marzahn.sankaku.log.RequestLog
import dev.marzahn.sankaku.net.ConnectivityState
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.request.get
import kotlinx.coroutines.runBlocking
import kotlinx.io.IOException
import kotlin.test.assertTrue

internal fun ConnectivityState.loseConnection() = apply {
  val client = createAuthClient(
    MockEngine { throw IOException("unreachable") },
    RequestLog(),
    RateLimiter(limits = emptyMap()),
    this,
  )
  runBlocking { runCatching { client.get("https://sankakuapi.com/posts") } }
  assertTrue(unreachable.value)
}
