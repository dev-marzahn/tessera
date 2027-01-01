package dev.marzahn.sankaku.net

import dev.marzahn.sankaku.Fixtures
import dev.marzahn.sankaku.Harness
import dev.marzahn.sankaku.api.ApiError
import dev.marzahn.sankaku.html
import dev.marzahn.sankaku.json
import io.ktor.http.HttpStatusCode
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConnectivityStateTest {
  @Test
  fun forbiddenFromTheApiSetsRejectedNotOffline() = runTest {
    var forbidden = true
    val h = Harness { if (forbidden) json("{}", HttpStatusCode.Forbidden) else json(Fixtures.page()) }
    h.session.restore()

    assertFailsWith<ApiError.Rejected> { h.posts.keyset(emptyList()) }
    assertTrue(h.connectivity.rejected.value)
    assertFalse(h.connectivity.offline.value)

    forbidden = false
    h.posts.keyset(emptyList())
    assertFalse(h.connectivity.rejected.value)
  }

  @Test
  fun nonJsonBodyFromTheApiSetsRejected() = runTest {
    val h = Harness { html() }
    h.session.restore()

    assertFailsWith<ApiError.Rejected> { h.posts.keyset(emptyList()) }

    assertTrue(h.connectivity.rejected.value)
    assertFalse(h.connectivity.offline.value)
  }
}
