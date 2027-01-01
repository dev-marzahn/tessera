package dev.marzahn.sankaku.features.books

import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import dev.marzahn.sankaku.api.RateLimiter
import dev.marzahn.sankaku.auth.AuthSession
import dev.marzahn.sankaku.auth.StoredTokens
import dev.marzahn.sankaku.data.BookPlace
import dev.marzahn.sankaku.data.ReadingProgress
import dev.marzahn.sankaku.testing.CompositionWithoutUi
import dev.marzahn.sankaku.testing.ResumedLifecycle
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.testing.composeWithoutUi
import dev.marzahn.sankaku.testing.mockEngine
import dev.marzahn.sankaku.testing.respondJson
import dev.marzahn.sankaku.testing.testTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class ShelfLoadTest {
  private val dispatcher = StandardTestDispatcher()
  private var shelfAsks = 0
  private val reader = BookReader { _, _ -> }

  private val fixture = TestKoin(
    dispatcher = dispatcher,
    overrides = { single { RateLimiter(limits = emptyMap()) } },
  ) {
    mockEngine(dispatcher) { request ->
      if ("order:reading" in request.url.parameters["tags"].orEmpty()) shelfAsks++
      respondJson(
        if (request.url.encodedPath.endsWith("/reading")) {
          """{ "success": true }"""
        } else {
          """{ "series": { "data": [] }, "pools": { "meta": {}, "data": [] } }"""
        },
      )
    }
  }

  @BeforeTest
  fun useTestMain() = Dispatchers.setMain(dispatcher)

  @AfterTest
  fun stop() {
    fixture.stop()
    Dispatchers.resetMain()
  }

  private fun showingShelf(
    tokens: StoredTokens?,
    plain: Boolean = true,
    test: TestScope.(CompositionWithoutUi) -> Unit,
  ) = runTest(dispatcher) {
    fixture.start(tokens = tokens)
    fixture.get<AuthSession>().restore()
    val shelf = ContinueReadingViewModel(fixture.get(), fixture.get(), fixture.get(), fixture.get())
    val lifecycle = ResumedLifecycle()
    val list = composeWithoutUi {
      CompositionLocalProvider(LocalLifecycleOwner provides lifecycle) {
        ShowShelfWhileUncovered(shelf, plain, reader)
      }
    }
    test(list)
    shelf.viewModelScope.cancel()
  }

  @Test
  fun placesSavedUnderTheOpenReaderAskForTheShelfOnceItCloses() = showingShelf(testTokens()) { list ->
    assertEquals(1, shelfAsks)
    val progress = fixture.get<ReadingProgress>()
    list.change { reader.open("r1") }

    repeat(3) { page ->
      list.change { progress.save("r1", BookPlace(sequence = page, page = page + 1, pages = 3)) }
    }
    assertEquals(3, progress.landed.value)
    assertEquals(1, shelfAsks)

    list.change { reader.close() }
    assertEquals(2, shelfAsks)
  }

  @Test
  fun signedOutTheShelfIsNeverAskedFor() = showingShelf(tokens = null) { assertEquals(0, shelfAsks) }

  @Test
  fun aSearchAsksForNoShelf() = showingShelf(testTokens(), plain = false) { assertEquals(0, shelfAsks) }
}
