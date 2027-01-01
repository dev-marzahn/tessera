package dev.marzahn.sankaku.features.books

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.github.panpf.zoomimage.util.setMainThreadChecker
import dev.marzahn.sankaku.testing.OFF_THREAD_WAIT_TIMEOUT_MS
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.testing.awaitUntil
import dev.marzahn.sankaku.testing.mockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("books")
class BookReaderPageTest {
  private val givenPlaces = mutableListOf<Pair<String, Int>>()
  private val koinPlaces = mutableListOf<Pair<String, Int>>()
  private val givenReader = BookReader { id, place -> givenPlaces += id to place.sequence }
  private val koinReader = BookReader { id, place -> koinPlaces += id to place.sequence }

  private val fixture = TestKoin(overrides = { single { koinReader } }) {
    mockEngine { request ->
      val isBook = request.url.encodedPath.startsWith("/pools/")
      respond(
        if (isBook) BookReaderTest.BOOK_JSON else """{ "meta": {}, "data": [] }""",
        HttpStatusCode.OK,
        headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
      )
    }
  }

  @AfterTest
  fun stop() = fixture.stop()

  @Test
  fun aPlaceReachedInABookGoesToTheReaderThePageWasGiven() = runDesktopComposeUiTest(
    width = BookReaderTest.WIDTH,
    height = BookReaderTest.HEIGHT,
  ) {
    setMainThreadChecker { true }
    fixture.start()
    val readers = listOf(givenReader, koinReader)
    readers.forEach { it.open(BookReaderTest.BOOK) }
    setContent { BookReaderPage(givenReader) }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) {
      onAllNodesWithContentDescription("Page 1 of 4").fetchSemanticsNodes().isNotEmpty()
    }
    waitForIdle()

    repeat(6) {
      onRoot().performKeyInput { pressKey(Key.Spacebar) }
      mainClock.advanceTimeBy(1_000)
      waitForIdle()
    }
    runOnIdle { readers.forEach(BookReader::close) }

    assertEquals(emptyList(), koinPlaces.toList(), "Koin's reader")
    assertEquals(listOf(BookReaderTest.BOOK to 3), givenPlaces.toList(), "the given reader")
  }
}
