package dev.marzahn.sankaku.net

import dev.marzahn.sankaku.Fixtures
import dev.marzahn.sankaku.Harness
import dev.marzahn.sankaku.api.ApiError
import dev.marzahn.sankaku.json
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class NetworkWatcherTest {
  private val wifi = Any()

  @Test
  fun aResponseBeforeTheCallbackStillLeavesTheFailedLoadsToRetry() = runTest {
    var fail = true
    val h = Harness { if (fail) throw IOException("unreachable") else json(Fixtures.page()) }
    h.session.restore()
    assertFailsWith<ApiError.Network> { h.posts.keyset(emptyList()) }

    fail = false
    h.posts.keyset(emptyList())
    assertFalse(h.connectivity.offline.value)
    NetworkWatcher(h.connectivity).onDefaultNetwork(wifi, validated = true)

    assertEquals(1, h.connectivity.retryRequests.value)
    assertFalse(h.connectivity.connectionFailedSinceRetry)
  }
}
