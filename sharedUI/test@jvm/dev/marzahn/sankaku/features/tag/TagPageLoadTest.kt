package dev.marzahn.sankaku.features.tag

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.marzahn.sankaku.api.RateLimiter
import dev.marzahn.sankaku.net.ConnectivityState
import dev.marzahn.sankaku.testing.CompositionWithoutUi
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.testing.composeWithoutUi
import dev.marzahn.sankaku.testing.mockEngine
import dev.marzahn.sankaku.testing.respondJson
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class TagPageLoadTest {
  private enum class Sankaku { Answers, Unreachable, InTrouble }

  private val dispatcher = StandardTestDispatcher()
  private val requests = mutableListOf<String>()
  private var sankaku = Sankaku.Answers
  private var shown by mutableStateOf(true)
  private lateinit var load: TagPageLoad

  private val fixture = TestKoin(
    dispatcher = dispatcher,
    overrides = { single { RateLimiter(limits = emptyMap()) } },
  ) {
    mockEngine(dispatcher) { request ->
      requests += request.url.encodedPath
      when (sankaku) {
        Sankaku.Answers -> respondJson("""{ "tag": { "id": "1", "name": "Smile", "tagName": "smile" } }""")
        Sankaku.Unreachable -> throw IOException("unreachable")
        Sankaku.InTrouble -> respondJson("""{ "code": "oops" }""", HttpStatusCode.InternalServerError)
      }
    }
  }

  @BeforeTest
  fun start() = fixture.start()

  @AfterTest
  fun stop() = fixture.stop()

  private fun TestScope.openPage() =
    composeWithoutUi { load = rememberTagPageLoad("smile", shown, fixture.get(), fixture.get()) }

  private fun CompositionWithoutUi.show(on: Boolean) = change { shown = on }

  private fun CompositionWithoutUi.connectionComesBack() = change {
    sankaku = Sankaku.Answers
    fixture.get<ConnectivityState>().requestRetry()
  }

  @Test
  fun aPageThatCouldntReachSankakuLoadsAgainOnceWhenTheConnectionIsBack() = runTest(dispatcher) {
    sankaku = Sankaku.Unreachable
    val page = openPage()
    assertIs<TagPageState.Failed>(load.state)
    assertEquals(1, requests.size)

    page.connectionComesBack()
    assertIs<TagPageState.Loaded>(load.state)
    assertEquals(2, requests.size)

    page.connectionComesBack()
    assertEquals(2, requests.size)
  }

  @Test
  fun aPageSankakuRefusedWaitsForRetry() = runTest(dispatcher) {
    sankaku = Sankaku.InTrouble
    val page = openPage()

    page.connectionComesBack()
    assertEquals(1, requests.size)

    page.change { load.retry() }
    assertEquals(2, requests.size)
  }

  @Test
  fun aHiddenPageWaitsToBeShownBeforeItLoadsAgain() = runTest(dispatcher) {
    sankaku = Sankaku.Unreachable
    val page = openPage()

    page.show(false)
    page.connectionComesBack()
    assertEquals(1, requests.size)

    page.show(true)
    assertEquals(2, requests.size)
  }

  @Test
  fun aLoadedPageHiddenAndShownAgainAsksNothingMore() = runTest(dispatcher) {
    val page = openPage()

    page.show(false)
    page.show(true)

    assertEquals(listOf("/tag-and-wiki/name/smile"), requests)
  }
}
