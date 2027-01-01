package dev.marzahn.sankaku.update

import dev.marzahn.sankaku.Fixtures
import dev.marzahn.sankaku.Harness
import dev.marzahn.sankaku.NOW
import dev.marzahn.sankaku.PUBLIC_REPO_URL
import dev.marzahn.sankaku.UNVERSIONED_APP_VERSION
import dev.marzahn.sankaku.api.BrowserFingerprint
import dev.marzahn.sankaku.api.HeaderSet
import dev.marzahn.sankaku.auth.InMemoryTokenStore
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.json
import dev.marzahn.sankaku.storedTokens
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class UpdateCheckTest {
  private class MovableClock(var now: Instant = NOW) : Clock {
    override fun now(): Instant = now
  }

  private fun release(tag: String, url: String = "$PUBLIC_REPO_URL/releases/tag/$tag") =
    """{ "tag_name": "$tag", "html_url": "$url", "name": "Tessera $tag", "draft": false, "prerelease": false }"""

  private class Fixture(
    val file: InMemoryTextFile = InMemoryTextFile(),
    val clock: MovableClock = MovableClock(),
    current: String = "100.0.0",
    handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
  ) {
    val requests = mutableListOf<HttpRequestData>()
    val check = UpdateCheck(
      file,
      createGitHubClient(MockEngine { requests += it; handler(it) }),
      clock,
      ReleaseVersion.installed(current),
    )
  }

  @Test
  fun versionsCompareAsNumbersInTheVxyzScheme() {
    assertEquals(ReleaseVersion(100, 0, 0), ReleaseVersion.parse("v100.0.0"))
    assertEquals(ReleaseVersion(100, 0, 0), ReleaseVersion.parse("100.0.0"))
    assertTrue(ReleaseVersion.parse("v100.10.0")!! > ReleaseVersion.parse("v100.9.0")!!)
    assertTrue(ReleaseVersion.parse("v101.0.0")!! > ReleaseVersion.parse("v100.99.99")!!)
    assertTrue(ReleaseVersion.parse("v100.0.1")!! > ReleaseVersion.parse("v100.0.0")!!)
    assertEquals(0, ReleaseVersion.parse("v100.0.0")!!.compareTo(ReleaseVersion.parse("100.0.0")!!))
    listOf("", "v100", "v100.0", "v100.0.0-rc1", "latest", "v1.2.3.4", "vx.y.z").forEach {
      assertNull(ReleaseVersion.parse(it), it)
    }
  }

  @Test
  fun aNewerReleaseIsAvailableWithItsPage() = runTest {
    val f = Fixture { json(release("v100.1.0")) }
    f.check.checkIfDue()
    advanceUntilIdle()
    assertEquals(
      AvailableUpdate(ReleaseVersion(100, 1, 0), "$PUBLIC_REPO_URL/releases/tag/v100.1.0"),
      f.check.available.value,
    )
    assertEquals(1, f.requests.size)
    assertEquals(LATEST_RELEASE_URL, f.requests.single().url.toString())
  }

  @Test
  fun aPrereleaseBuildComparesAsTheStableReleaseItFollows() = runTest {
    val newer = Fixture(current = "100.4.0+12.fa9720c") { json(release("v100.5.0")) }
    newer.check.checkIfDue()
    advanceUntilIdle()
    assertEquals(ReleaseVersion(100, 5, 0), newer.check.available.value?.version)

    val same = Fixture(current = "100.4.0+12.fa9720c") { json(release("v100.4.0")) }
    same.check.checkIfDue()
    advanceUntilIdle()
    assertNull(same.check.available.value)
  }

  @Test
  fun aBuildGivenNoVersionIsOfferedNoUpdate() = runTest {
    val f = Fixture(current = UNVERSIONED_APP_VERSION) { json(release("v100.5.0")) }
    f.check.checkIfDue()
    advanceUntilIdle()
    assertEquals(1, f.requests.size)
    assertNull(f.check.available.value)
  }

  @Test
  fun malformedBuildMetadataIsNotAnUpdate() = runTest {
    val f = Fixture { json(release("v100.5.0+..")) }
    f.check.checkIfDue()
    advanceUntilIdle()
    assertNull(f.check.available.value)
  }

  @Test
  fun theSameOrAnOlderReleaseIsNoUpdate() = runTest {
    listOf("v100.0.0", "v99.9.9").forEach { tag ->
      val f = Fixture { json(release(tag)) }
      f.check.checkIfDue()
      advanceUntilIdle()
      assertNull(f.check.available.value, tag)
    }
  }

  @Test
  fun noReleaseYetIsNoUpdateAndCountsAsTheDaysCheck() = runTest {
    val f = Fixture { json("""{ "message": "Not Found", "status": "404" }""", HttpStatusCode.NotFound) }
    f.check.checkIfDue()
    f.check.checkIfDue()
    advanceUntilIdle()
    assertNull(f.check.available.value)
    assertEquals(1, f.requests.size)
  }

  @Test
  fun asksAtMostOnceADay() = runTest {
    val clock = MovableClock()
    val f = Fixture(clock = clock) { json(release("v100.1.0")) }
    f.check.checkIfDue()
    clock.now = NOW + 23.hours
    f.check.checkIfDue()
    assertEquals(1, f.requests.size)
    clock.now = NOW + 24.hours
    f.check.checkIfDue()
    assertEquals(2, f.requests.size)
  }

  @Test
  fun theSwitchIsOnByDefaultAndOffAsksNothingAndHidesTheDot() = runTest {
    val file = InMemoryTextFile()
    val f = Fixture(file) { json(release("v100.1.0")) }
    assertTrue(f.check.enabled.value)
    f.check.checkIfDue()
    advanceUntilIdle()
    assertEquals(ReleaseVersion(100, 1, 0), f.check.available.value?.version)

    f.check.setEnabled(false)
    advanceUntilIdle()
    assertNull(f.check.available.value)

    val clock = MovableClock(NOW + 48.hours)
    val restarted = Fixture(file, clock) { json(release("v100.2.0")) }
    assertFalse(restarted.check.enabled.value)
    restarted.check.checkIfDue()
    advanceUntilIdle()
    assertTrue(restarted.requests.isEmpty())
    assertNull(restarted.check.available.value)
  }

  @Test
  fun theRequestCarriesNoSankakuHeadersTokensOrFingerprint() = runTest {
    val h = Harness(store = InMemoryTokenStore(storedTokens())) { request ->
      if (request.url.host == "api.github.com") json(release("v100.1.0")) else json(Fixtures.USER_ME)
    }
    h.session.restore()
    h.users.me()
    val sankaku = h.requests.last { it.url.host == "sankakuapi.com" }
    assertTrue(sankaku.headers[HttpHeaders.Authorization]!!.startsWith("Bearer "), "the main client is signed in")

    UpdateCheck(InMemoryTextFile(), createGitHubClient(h.engine), MovableClock()).checkIfDue()
    val github = h.requests.last()
    assertEquals("api.github.com", github.url.host)
    assertEquals("/repos/dev-marzahn/tessera/releases/latest", github.url.encodedPath)
    assertTrue(github.url.parameters.isEmpty())
    val names = github.headers.names().map { it.lowercase() }.toSet()
    assertFalse(HttpHeaders.Authorization.lowercase() in names)
    assertFalse(HttpHeaders.Cookie.lowercase() in names)
    assertTrue(names.none { it.startsWith("sec-ch-") }, "client hints: $names")
    HeaderSet.entries.flatMap { it.headers.entries }.forEach { (name, value) ->
      assertFalse(github.headers.getAll(name).orEmpty().contains(value), name)
      if (!name.equals(HttpHeaders.Accept, ignoreCase = true)) assertFalse(name.lowercase() in names, name)
    }
    val fingerprint = BrowserFingerprint.Current
    assertTrue(github.headers[HttpHeaders.UserAgent]!!.startsWith("Tessera/"))
    assertFalse(github.headers[HttpHeaders.UserAgent] == fingerprint.userAgent)
    assertTrue(
      github.headers.entries().none { (_, values) ->
        values.any { it.contains("old-access") || it.contains("old-refresh") }
      },
    )
    assertEquals("application/vnd.github+json", github.headers[HttpHeaders.Accept])
  }
}
