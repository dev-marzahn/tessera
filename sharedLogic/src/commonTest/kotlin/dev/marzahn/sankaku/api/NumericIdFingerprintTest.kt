package dev.marzahn.sankaku.api

import dev.marzahn.sankaku.Fixtures
import dev.marzahn.sankaku.Harness
import dev.marzahn.sankaku.auth.InMemoryTokenStore
import dev.marzahn.sankaku.json
import dev.marzahn.sankaku.storedTokens
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class NumericIdFingerprintTest {
  private val desktopSite = BrowserFingerprint(BrowserPlatform.AndroidDesktopSite)
  private val android = BrowserFingerprint(BrowserPlatform.Android)

  private fun harness(fingerprint: BrowserFingerprint) =
    Harness(InMemoryTokenStore(storedTokens()), fingerprint = fingerprint) { request ->
    val path = request.url.encodedPath
    when {
      path.endsWith("/favorite") -> json(Fixtures.FAVOURITE)
      path.endsWith("/reading") || path.endsWith("/destroy") ->
        json("""{ "success": true, "code": "x", "message": "x" }""")
      path.startsWith("/post/") -> json("[]")
      path == "/graphql" -> json("""{ "data": { "series": { "id": "s1", "name": "S", "books": [] } } }""")
      path.startsWith("/pools/") -> json("""{ "id": "b1", "posts": [] }""")
      else -> json(Fixtures.page())
    }
  }

  private fun HttpRequestData.userAgent() = headers[HttpHeaders.UserAgent]

  private fun HttpRequestData.platformHint() = headers["sec-ch-ua-platform"]

  @Test
  fun aNumericIdGoesOutAsAndroidChromeAndAnythingElseAsTheDesktopSite() = runTest {
    val h = harness(desktopSite)
    h.session.restore()
    val books = BooksApi(h.mainClient)

    h.posts.favourite("12345678")
    h.posts.keyset(listOf("id:12345678"))
    books.pages("4012")
    books.saveReading("4012", 1)
    books.booksOf("12345678")
    books.series("31337")
    books.clearReading("4012")
    val legacy = h.requests
    h.clearRequests()

    h.posts.favourite("aB3dE5gH7jK")
    h.posts.keyset(listOf("blue_hair", "order:popularity"))
    books.pages("bK2mN4pQ6rT")
    books.firstPages("bK2mN4pQ6rT")
    books.booksOf("aB3dE5gH7jK")
    books.series("sR7tU9vW1xY")
    books.clearReading("bK2mN4pQ6rT")
    val current = h.requests.toList()

    for (request in legacy) {
      assertEquals(android.userAgent, request.userAgent(), request.url.encodedPath)
      assertEquals(android.clientHints["sec-ch-ua-platform"], request.platformHint(), request.url.encodedPath)
    }
    for (request in current) {
      assertEquals(desktopSite.userAgent, request.userAgent(), request.url.encodedPath)
      assertEquals(desktopSite.clientHints["sec-ch-ua-platform"], request.platformHint(), request.url.encodedPath)
    }
  }
}
