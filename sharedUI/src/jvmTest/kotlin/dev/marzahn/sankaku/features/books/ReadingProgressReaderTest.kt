package dev.marzahn.sankaku.features.books

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.github.panpf.zoomimage.util.setMainThreadChecker
import dev.marzahn.sankaku.READING_FILE
import dev.marzahn.sankaku.Route
import androidx.compose.runtime.remember
import dev.marzahn.sankaku.tabs.ClosedTabUndo
import dev.marzahn.sankaku.tabs.SortDeck
import dev.marzahn.sankaku.tabs.TabsController
import dev.marzahn.sankaku.tabs.UpNextState
import dev.marzahn.sankaku.tabs.noTips
import dev.marzahn.sankaku.api.dto.BookDto
import dev.marzahn.sankaku.data.BookPlace
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.ReadingProgress
import dev.marzahn.sankaku.data.SavedReading
import dev.marzahn.sankaku.data.TextFile
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.testing.testTokens
import dev.marzahn.sankaku.testing.mockEngine
import dev.marzahn.sankaku.testing.unconfinedAppScope
import kotlinx.coroutines.Dispatchers
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Tag
import org.koin.mp.KoinPlatform
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import dev.marzahn.sankaku.testing.OFF_THREAD_WAIT_TIMEOUT_MS
import dev.marzahn.sankaku.testing.awaitUntil

@OptIn(ExperimentalTestApi::class)
@Tag("ui")
@Tag("books")
class ReadingProgressReaderTest {
  private val puts = Collections.synchronizedList(mutableListOf<Pair<String, Int>>())
  private val sentinels = AtomicInteger()
  private var barriers = 0
  private var bookJson = BookReaderTest.BOOK_JSON

  private val lifecycle = object : LifecycleOwner {
    val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    override val lifecycle: Lifecycle get() = registry
  }

  private val fixture = TestKoin {
    mockEngine(Dispatchers.Unconfined) { request ->
      val path = request.url.encodedPath
      val body = when {
        request.method == HttpMethod.Put && path.endsWith("/reading") -> {
          val bookId = path.removePrefix("/pools/").removeSuffix("/reading")
          val sequence =
            Json.parseToJsonElement((request.body as TextContent).text)
              .jsonObject["sequence"]!!
              .jsonPrimitive
              .content
              .toInt()
          if (bookId == SENTINEL) sentinels.incrementAndGet() else puts += bookId to sequence
          """{ "success": true }"""
        }
        path.startsWith("/pools/") -> bookJson
        else -> """{ "meta": {}, "data": [] }"""
      }
      respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
    }
  }

  private fun startFixtureKoin(signedIn: Boolean = true, readings: String? = null) {
    setMainThreadChecker { true }
    fixture.start(
      tokens = if (signedIn) testTokens() else null,
      overrides = {
        unconfinedAppScope()
        single<TextFile>(READING_FILE) { InMemoryTextFile(readings) }
      },
    )
  }

  @AfterTest
  fun stop() = fixture.stop()

  private fun reader(): BookReader = KoinPlatform.getKoin().get()

  private fun ComposeUiTest.openBook(
    json: String = BookReaderTest.BOOK_JSON,
    signedIn: Boolean = true,
    readings: String? = null,
    page: Int = 1,
  ) {
    bookJson = json
    startFixtureKoin(signedIn, readings)
    setContent {
      CompositionLocalProvider(LocalLifecycleOwner provides lifecycle) { BookReaderPage() }
    }
    runOnIdle { reader().open(BookReaderTest.BOOK, "Fixture") }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) {
      onAllNodesWithContentDescription("Page $page of 4").fetchSemanticsNodes().isNotEmpty()
    }
    waitForIdle()
  }

  private fun ComposeUiTest.press(key: Key, times: Int = 1) = repeat(times) {
    onRoot().performKeyInput { pressKey(key) }
    mainClock.advanceTimeBy(1_000, ignoreFrameDuration = true)
    waitForIdle()
  }

  private fun ComposeUiTest.sent(count: Int): List<Pair<String, Int>> {
    val progress = KoinPlatform.getKoin().get<ReadingProgress>()
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { puts.size >= count && progress.landed.value >= count + barriers }
    waitForIdle()
    return puts.toList()
  }

  private fun ComposeUiTest.flushOutbox(): List<Pair<String, Int>> {
    val progress = KoinPlatform.getKoin().get<ReadingProgress>()
    val expected = ++barriers
    progress.save(SENTINEL, BookPlace(sequence = 0, page = 1, pages = 1))
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) {
      sentinels.get() >= expected && progress.landed.value >= puts.size + expected
    }
    waitForIdle()
    return puts.toList()
  }

  @Test
  fun progressIsSentOncePerTriggerAndNeverPerPage() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    openBook()
    press(Key.Spacebar, times = 6)
    assertTrue(flushOutbox().isEmpty(), "sent per page: $puts")

    runOnIdle { lifecycle.registry.currentState = Lifecycle.State.CREATED }
    assertEquals(listOf(BookReaderTest.BOOK to 3), sent(1))
    runOnIdle { lifecycle.registry.currentState = Lifecycle.State.RESUMED }
    runOnIdle { lifecycle.registry.currentState = Lifecycle.State.CREATED }
    runOnIdle { lifecycle.registry.currentState = Lifecycle.State.RESUMED }
    assertEquals(1, flushOutbox().size)

    press(Key.PageUp, times = 6)
    press(Key.Escape)
    assertEquals(listOf(BookReaderTest.BOOK to 3, BookReaderTest.BOOK to 0), sent(2))
  }

  @Test
  fun aKeptBooksTabSendsItsProgressInTheBackgroundAndWhenLeft() = runDesktopComposeUiTest(
    width = WIDTH,
    height = HEIGHT,
  ) {
    bookJson = BookReaderTest.BOOK_JSON
    startFixtureKoin()
    var shown by mutableStateOf(true)
    setContent {
      CompositionLocalProvider(LocalLifecycleOwner provides lifecycle) {
        if (shown) {
          val tabs = remember { TabsController() }
          val undo = remember { ClosedTabUndo(tabs) }
          KeptBookScreen(
            Route.Book(BookReaderTest.BOOK, "Fixture"),
            tabs = tabs,
            undo = undo,
            upNext = remember { UpNextState(tabs, KoinPlatform.getKoin().get(), SortDeck(tabs, undo), noTips()) },
          )
        }
      }
    }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) {
      onAllNodesWithContentDescription("Page 1 of 4").fetchSemanticsNodes().isNotEmpty()
    }
    waitForIdle()
    onRoot().performClick()
    press(Key.Spacebar, times = 6)
    assertTrue(flushOutbox().isEmpty(), "sent per page: $puts")

    runOnIdle { lifecycle.registry.currentState = Lifecycle.State.CREATED }
    assertEquals(listOf(BookReaderTest.BOOK to 3), sent(1))
    runOnIdle { lifecycle.registry.currentState = Lifecycle.State.RESUMED }

    press(Key.PageUp, times = 6)
    runOnIdle { shown = false }
    assertEquals(listOf(BookReaderTest.BOOK to 3, BookReaderTest.BOOK to 0), sent(2))
  }

  @Test
  fun aMoveToAnotherBookSendsTheOneLeftOnce() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    openBook()
    press(Key.Spacebar, times = 2)
    runOnIdle { reader().open("other", "Other") }
    val sent = sent(1)
    assertEquals(1, sent.size)
    assertEquals(BookReaderTest.BOOK, sent.single().first)
    assertTrue(sent.single().second > 0, "a page past the first: $sent")
    runOnIdle { reader().close() }
    assertEquals(1, flushOutbox().size)
  }

  @Test
  fun aSavedBookOpensAtItsPlaceAndALookKeepsIt() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    openBook(SAVED_BOOK_JSON, page = 3)
    assertEquals(0f, onNodeWithContentDescription("Page 3 of 4").getBoundsInRoot().top.value, 0.5f)
    onNodeWithText(resumeLabel(3)).assertExists()
    onNodeWithText(START_OVER).assertExists()
    press(Key.Escape)
    assertEquals(null, savedSequence(signedIn = true))
    assertTrue(flushOutbox().isEmpty(), "a look overwrote the saved place: $puts")
  }

  @Test
  fun signedOutASavedBookOpensAtItsPlaceAndALookKeepsIt() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    openBook(signedIn = false, readings = SAVED_READINGS, page = 3)
    assertEquals(0f, onNodeWithContentDescription("Page 3 of 4").getBoundsInRoot().top.value, 0.5f)
    onNodeWithText(resumeLabel(3)).assertExists()
    press(Key.Escape)
    assertEquals(2, savedSequence(signedIn = false))
  }

  @Test
  fun startOverGoesToPage1AndSavesIt() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    openBook(SAVED_BOOK_JSON, page = 3)
    onNodeWithText(START_OVER).performClick()
    mainClock.advanceTimeBy(1_000, ignoreFrameDuration = true)
    waitForIdle()
    assertEquals(0f, onNodeWithContentDescription("Page 1 of 4").getBoundsInRoot().top.value, 0.5f)
    assertTrue(onAllNodesWithText(START_OVER).fetchSemanticsNodes().isEmpty(), "the chip goes once used")
    press(Key.Escape)
    assertEquals(listOf(BookReaderTest.BOOK to 0), sent(1))
  }

  @Test
  fun aBookOpenedOnItsOwnEndsWithFinishedAndClose() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    openBook()
    press(Key.Spacebar, times = 8)
    onNodeWithText(FINISHED).assertExists()
    assertTrue(onAllNodesWithText(BACK_TO_BOOKS).fetchSemanticsNodes().isEmpty())
    assertTrue(onAllNodesWithContentDescription("$NEXT_RESULT:", substring = true).fetchSemanticsNodes().isEmpty())
    onNodeWithText(CLOSE_BOOK).performClick()
    mainClock.advanceTimeBy(2_000, ignoreFrameDuration = true)
    waitForIdle()
    assertEquals(null, reader().session.value)
  }

  @Test
  fun aFinishedBookOpensAtPage1WithNoChip() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    openBook(FINISHED_BOOK_JSON)
    assertEquals(0f, onNodeWithContentDescription("Page 1 of 4").getBoundsInRoot().top.value, 0.5f)
    assertTrue(onAllNodesWithText(START_OVER).fetchSemanticsNodes().isEmpty())
  }

  private fun savedSequence(signedIn: Boolean): Int? =
    KoinPlatform.getKoin()
      .get<ReadingProgress>()
      .savedOf(BookDto(id = BookReaderTest.BOOK, postCount = 5), signedIn)
      ?.sequence

  @Test
  fun signedInAfterStartOverThePlaceFollowsTheReader() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    openBook(SAVED_BOOK_JSON, page = 3)
    onNodeWithText(START_OVER).performClick()
    mainClock.advanceTimeBy(1_000)
    press(Key.Spacebar)
    press(Key.Escape)
    assertEquals(listOf(BookReaderTest.BOOK to 1), sent(1))
  }

  @Test
  fun signedOutAfterStartOverThePlaceFollowsTheReader() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    openBook(signedIn = false, readings = SAVED_READINGS, page = 3)
    onNodeWithText(START_OVER).performClick()
    mainClock.advanceTimeBy(1_000)
    press(Key.Spacebar)
    press(Key.Escape)
    assertEquals(1, savedSequence(signedIn = false))
  }

  @Test
  fun readingOnFromTheSavedPageSavesTheNewPlace() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    openBook(SAVED_BOOK_JSON, page = 3)
    press(Key.Spacebar, times = 6)
    assertTrue(onAllNodesWithText(resumeLabel(3)).fetchSemanticsNodes().isEmpty(), "the chip goes once the strip moves")
    press(Key.Escape)
    assertEquals(listOf(BookReaderTest.BOOK to 3), sent(1))
  }

  @Test
  fun aCoverShowsABarWhenStartedAndReadWhenFinished() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    startFixtureKoin()
    val book = BookDto(id = "b1", nameEn = "A book", postCount = 10)
    var reading: SavedReading? by mutableStateOf(SavedReading(sequence = 3, page = 4, pages = 10, finished = false))
    setContent {
      BookRow(
        book,
        book.rowText(reading),
        locked = true,
        signedIn = true,
        onOpen = {},
        onOpenInNewTab = {},
        modifier = Modifier.width(400.dp),
      )
    }
    waitForIdle()
    assertEquals(1, onAllNodesWithTag(COVER_PROGRESS_TAG, useUnmergedTree = true).fetchSemanticsNodes().size)
    assertTrue(onAllNodesWithTag(COVER_READ_TAG, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    onNodeWithText("Page 4 / 10", substring = true, useUnmergedTree = true).assertExists()

    reading = SavedReading(sequence = 9, page = 10, pages = 10, finished = true)
    waitForIdle()
    assertTrue(onAllNodesWithTag(COVER_PROGRESS_TAG, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    assertEquals(1, onAllNodesWithTag(COVER_READ_TAG, useUnmergedTree = true).fetchSemanticsNodes().size)

    reading = null
    waitForIdle()
    assertTrue(onAllNodesWithTag(COVER_PROGRESS_TAG, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    assertTrue(onAllNodesWithTag(COVER_READ_TAG, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
  }

  private companion object {
    const val SENTINEL = "sentinel"
    const val WIDTH = BookReaderTest.WIDTH
    const val HEIGHT = BookReaderTest.HEIGHT

    val SAVED_BOOK_JSON = BookReaderTest.BOOK_JSON.replaceFirst(
      "\"post_count\": 5,",
      """"post_count": 5, "reading": { "current_page": 3, "sequence": 2, "percent": 60 },""",
    )

    val FINISHED_BOOK_JSON = BookReaderTest.BOOK_JSON.replaceFirst(
      "\"post_count\": 5,",
      """"post_count": 5, "reading": { "current_page": 5, "sequence": 4, "percent": 100 },""",
    )

    val SAVED_READINGS = """{ "version": 1, "books": [{ "i": "${BookReaderTest.BOOK}", "s": 2, "p": 3, "n": 4 }] }"""
  }
}
