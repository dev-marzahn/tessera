package dev.marzahn.sankaku.cli

import dev.marzahn.sankaku.api.RateLimiter
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource

class ReportLocaleTest {
  @Test
  fun `backlog report prints a decimal point under a decimal-comma locale`() {
    val engine = MockEngine { request ->
      val body = when {
        request.url.encodedPath.startsWith("/tag-and-wiki/name/") ->
          """{"tag":{"id":"t1","name":"scenery","type":0,"post_count":100}}"""
        request.url.parameters["limit"] == "20" ->
          """{"meta":{"next":null,"prev":null},"data":[]}"""
        else ->
          """{"meta":{"next":null,"prev":null},"data":[{"id":"p1","md5":"m1","rating":"s","status":"active",""" +
            """"tags":[{"id":"t1","name":"scenery","type":0,"post_count":105}]}]}"""
      }
      respond(body, HttpStatusCode.OK, jsonHeaders)
    }
    val output = withFormatLocale(Locale.GERMAN) {
      captureStdout {
        val discovery = BacklogDiscovery(emptyMap(), engine, RateLimiter(limits = emptyMap()))
        try {
          runBlocking { discovery.run() }
        } finally {
          discovery.close()
        }
      }
    }
    assertTrue("= tag-and-wiki: no (+5.00%)" in output, "expected decimal point in backlog output:\n$output")
    assertFalse("+5,00%" in output, "unexpected decimal comma in backlog output:\n$output")
  }

  @Test
  fun `rate probe report prints a decimal point under a decimal-comma locale`() {
    val timeSource = TestTimeSource()
    val engine = MockEngine { request ->
      val body = when (request.url.encodedPath) {
        "/auth/token" ->
          """{"access_token":"login-token"}"""
        "/sso/token-exchange" ->
          """{"access_token":"access-token","refresh_token":"refresh-token","access_token_ttl":3600,""" +
            """"refresh_token_ttl":7200,"current_user":{"id":"1","name":"tester"}}"""
        else -> {
          timeSource += 500.milliseconds
          """{"meta":{"next":null,"prev":null},"data":[]}"""
        }
      }
      respond(body, HttpStatusCode.OK, jsonHeaders)
    }
    val output = withFormatLocale(Locale.GERMAN) {
      captureStdout {
        val probe = RateProbe(
          env = mapOf("SANKAKU_LOGIN" to "tester", "SANKAKU_PASSWORD" to "secret"),
          levels = listOf(1.0),
          levelSeconds = 1,
          engine = engine,
          timeSource = timeSource,
        )
        try {
          runBlocking { probe.run() }
        } finally {
          probe.close()
        }
      }
    }
    assertTrue(
      "1.0 · 1 · 2.0 · 200×1 · 500/500/500" in output.lines(),
      "expected decimal point in rate output:\n$output",
    )
    assertFalse("2,0" in output, "unexpected decimal comma in rate output:\n$output")
  }

  private fun withFormatLocale(locale: Locale, block: () -> String): String {
    val previous = Locale.getDefault(Locale.Category.FORMAT)
    Locale.setDefault(Locale.Category.FORMAT, locale)
    return try {
      block()
    } finally {
      Locale.setDefault(Locale.Category.FORMAT, previous)
    }
  }

  private fun captureStdout(block: () -> Unit): String {
    val previous = System.out
    val buffer = ByteArrayOutputStream()
    System.setOut(PrintStream(buffer, true, StandardCharsets.UTF_8))
    try {
      block()
    } finally {
      System.setOut(previous)
    }
    return buffer.toString(StandardCharsets.UTF_8)
  }

  private companion object {
    val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
  }
}
