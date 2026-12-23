package dev.marzahn.sankaku.features.books

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.github.panpf.zoomimage.util.setMainThreadChecker
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.dto.BookDto
import dev.marzahn.sankaku.auth.AuthSession
import dev.marzahn.sankaku.data.BookPlace
import dev.marzahn.sankaku.data.ReadingProgress
import dev.marzahn.sankaku.data.SavedReading
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.testing.testTokens
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.koin.mp.KoinPlatform
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import dev.marzahn.sankaku.testing.OFF_THREAD_WAIT_TIMEOUT_MS
import dev.marzahn.sankaku.testing.awaitUntil

@OptIn(ExperimentalTestApi::class)
@Tag("books")
class ContinueReadingTest {
  private val reader = BookReader { _, _ -> }

  private val listed = CopyOnWriteArrayList<String>()

  private val fixture = TestKoin {
    MockEngine { request ->
      val path = request.url.encodedPath
      val tags = request.url.parameters["tags"].orEmpty()
      if (path == "/poolseriesv2") listed += tags
      val firstPage = (request.url.parameters["page"] ?: "1") == "1"
      val body = when {
        request.method == HttpMethod.Put && path.endsWith("/reading") -> """{ "success": true }"""
        path == "/poolseriesv2" && "order:reading" in tags -> READING_JSON
        path == "/poolseriesv2" -> if (firstPage) LIST_JSON else EMPTY_LIST_JSON
        path.startsWith("/pools/") -> bookJson(path.removePrefix("/pools/"))
        else -> """{ "meta": {}, "data": [] }"""
      }
      respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
    }
  }

  private fun startFixtureKoin(signedIn: Boolean) {
    setMainThreadChecker { true }
    fixture.start(tokens = if (signedIn) testTokens() else null)
  }

  @AfterTest
  fun stop() = fixture.stop()

  private fun ComposeUiTest.showList(route: Route.Books = Route.Books(), signedIn: Boolean = true) {
    startFixtureKoin(signedIn)
    setContent {
      Box {
        BookListScreen(route, reader = reader)
        BookReaderPage(reader)
      }
    }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { onAllNodesWithTag(BOOK_ROW_TAG).fetchSemanticsNodes().size >= 3 }
    mainClock.advanceTimeBy(1_000)
    waitForIdle()
  }

  private fun ComposeUiTest.shelf(): List<String> =
    onAllNodesWithTag(SHELF_BOOK_TAG).fetchSemanticsNodes().map { node ->
      node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text }
        .first { it.startsWith("Reading ") }
    }

  @Test
  @Tag("heavy")
  fun theShelfListsTheStartedUnfinishedBooksInSankakusOrder() = runDesktopComposeUiTest(
    width = WIDTH,
    height = HEIGHT,
  ) {
    showList()
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { shelf().isNotEmpty() }
    assertEquals(listOf("Reading one", "Reading three"), shelf())
    assertTrue(onAllNodesWithText(CONTINUE_READING).fetchSemanticsNodes().isNotEmpty())
    assertTrue(onAllNodesWithText("Page 2 / 3", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    assertTrue("order:reading" in listed, "$listed")
  }

  @Test
  @Tag("heavy")
  fun aBookOnTheShelfOpensAtItsSavedPage() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    showList()
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { shelf().isNotEmpty() }
    onAllNodesWithTag(SHELF_BOOK_TAG)[0].performClick()
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) {
      onAllNodesWithContentDescription("Page 2 of 3").fetchSemanticsNodes().isNotEmpty()
    }
    mainClock.advanceTimeBy(1_000)
    waitForIdle()
    assertEquals("r1", reader.shown.value?.id)
    val shown = onAllNodesWithContentDescription("Page 2 of 3").fetchSemanticsNodes()
      .map { it.boundsInRoot }.minBy { abs(it.left) }
    assertEquals(0f, shown.top, 0.5f)
  }

  @Test
  @Tag("heavy")
  fun placesSavedWhileTheReaderIsOpenAskForTheShelfOnceItCloses() = runDesktopComposeUiTest(
    width = WIDTH,
    height = HEIGHT,
  ) {
    showList()
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { shelf().isNotEmpty() }
    onAllNodesWithTag(SHELF_BOOK_TAG)[0].performClick()
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { reader.session.value != null }
    waitForIdle()
    fun asks() = listed.count { "order:reading" in it }
    val before = asks()
    val progress = KoinPlatform.getKoin().get<ReadingProgress>()

    repeat(3) { page ->
      val landed = progress.landed.value
      progress.save("r1", BookPlace(sequence = 0, page = page + 1, pages = 3))
      awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { progress.landed.value > landed }
      waitForIdle()
    }
    assertEquals(before, asks(), "nothing asked while the reader covers the shelf")

    runOnIdle { reader.close() }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { asks() > before }
    waitForIdle()
    assertEquals(before + 1, asks(), "asked once when the reader closes")
  }

  @Test
  @Tag("heavy")
  fun theShelfScrollsAwayWithTheRowsAndAWheelBringsItBack() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    showList()
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { shelf().isNotEmpty() }
    fun shelfTop() = onAllNodesWithTag(SHELF_TAG).fetchSemanticsNodes().single().boundsInRoot.top
    val shown = shelfTop()
    onRoot().performMouseInput {
      moveTo(center)
      scroll(30f)
    }
    mainClock.advanceTimeBy(1_000)
    waitForIdle()
    assertTrue(shelfTop() < shown - 50f, "the shelf scrolled away: ${shelfTop()} from $shown")
    onRoot().performMouseInput {
      moveTo(center)
      scroll(-2f)
    }
    mainClock.advanceTimeBy(2_000)
    waitForIdle()
    assertEquals(shown, shelfTop(), 0.5f)
  }

  @Test
  @Tag("heavy")
  fun aSignOutWhileTheShelfIsntShownForgetsItsBooks() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    showList()
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { shelf().isNotEmpty() }
    val koin = KoinPlatform.getKoin()
    val shelfModel = ContinueReadingViewModel(koin.get(), koin.get(), koin.get(), koin.get())
    runOnIdle { shelfModel.shown(true) }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { shelfModel.books.value.isNotEmpty() }
    runOnIdle { shelfModel.shown(false) }
    runBlocking { koin.get<AuthSession>().signOut() }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { shelfModel.books.value.isEmpty() }
  }

  @Test
  @Tag("heavy")
  fun signedOutThereIsNoShelf() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    showList(signedIn = false)
    assertEquals(emptyList(), shelf())
    assertTrue(listed.none { "order:reading" in it }, "asked for signed out: $listed")
  }

  @Test
  @Tag("heavy")
  fun aSearchHasNoShelf() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    showList(Route.Books(listOf("maid")))
    mainClock.advanceTimeBy(1_000)
    waitForIdle()
    assertEquals(emptyList(), shelf())
    assertTrue(listed.none { "order:reading" in it }, "$listed")
  }

  @Test
  fun theShelfLeavesOutWhatIsntStartedOrIsFinished() {
    val started = BookDto(id = "a")
    val read = BookDto(id = "b")
    val never = BookDto(id = "c")
    val places = mapOf(
      "a" to SavedReading(sequence = 1, page = 2, pages = 3, finished = false),
      "b" to SavedReading(sequence = 2, page = 3, pages = 3, finished = true),
    )
    assertEquals(listOf("a"), shelfBooks(listOf(read, started, never)) { book -> places[book.id] }.map { it.id })
  }

  private companion object {
    const val WIDTH = 600
    const val HEIGHT = 800

    fun bookItem(n: Int) =
      """{ "id": "b$n", "name_en": "Book $n", "rating": "s", "status": "active", "post_count": 2 }"""

    val LIST_JSON =
      """{ "series": { "data": [] }, "pools": { "meta": {}, "data": [ ${(1..4).joinToString { bookItem(it) }} ] } }"""
    const val EMPTY_LIST_JSON = """{ "series": { "data": [] }, "pools": { "meta": {}, "data": [] } }"""

    fun readingItem(n: Int, word: String, page: Int, percent: Int) = """
      { "id": "r$n", "name_en": "Reading $word", "rating": "s", "status": "active", "post_count": 3,
        "reading": { "current_page": $page, "sequence": ${page - 1}, "percent": $percent } }
    """.trimIndent()

    val READING_JSON = """{ "series": { "data": [] }, "pools": { "meta": {}, "data": [
      ${readingItem(1, "one", 2, 67)}, ${readingItem(2, "two", 3, 100)}, ${readingItem(3, "three", 1, 33)}
    ] } }"""

    fun pageJson(id: String, sequence: Int) = """
      { "id": "$id", "md5": "md5-$id", "rating": "s", "status": "active", "sequence": $sequence,
        "file_type": "image/png", "width": 1000, "height": 1000, "sample_url": "https://fixture.invalid/$id.png" }
    """.trimIndent()

    fun bookJson(id: String): String = """
      { "id": "$id", "name_en": "Reading", "rating": "s", "post_count": 3,
        "reading": { "current_page": 2, "sequence": 1, "percent": 67 },
        "posts": [ ${pageJson("$id-0", 0)}, ${pageJson("$id-1", 1)}, ${pageJson("$id-2", 2)} ] }
    """.trimIndent()
  }
}
