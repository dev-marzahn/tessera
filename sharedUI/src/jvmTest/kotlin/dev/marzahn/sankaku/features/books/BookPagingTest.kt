package dev.marzahn.sankaku.features.books

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.centerLeft
import androidx.compose.ui.test.centerRight
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import org.junit.jupiter.api.Tag
import kotlin.math.abs
import kotlin.test.assertTrue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import com.github.panpf.zoomimage.util.setMainThreadChecker
import dev.marzahn.sankaku.api.dto.BookDto
import dev.marzahn.sankaku.testing.TestKoin
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import dev.marzahn.sankaku.testing.OFF_THREAD_WAIT_TIMEOUT_MS
import dev.marzahn.sankaku.testing.awaitUntil
import dev.marzahn.sankaku.testing.mockEngine
import dev.marzahn.sankaku.testing.unconfinedAppScope
import kotlinx.coroutines.Dispatchers
import java.util.Collections

@OptIn(ExperimentalTestApi::class)
@Tag("ui")
@Tag("books")
class BookPagingTest {
  private val reader = BookReader { _, _ -> }
  private val seriesAsked = Collections.synchronizedList(mutableListOf<String>())
  private val booksAsked = Collections.synchronizedList(mutableListOf<String>())

  private val fixture = TestKoin {
    mockEngine(Dispatchers.Unconfined) { request ->
      val path = request.url.encodedPath
      val body = when {
        path == "/graphql" -> SERIES_JSON.also { seriesAsked += path }
        path.startsWith("/pools/") -> path.removePrefix("/pools/").let { booksAsked += it; bookJson(it) }
        else -> """{ "meta": {}, "data": [] }"""
      }
      respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
    }
  }

  private fun startFixtureKoin() {
    setMainThreadChecker { true }
    fixture.start(overrides = { unconfinedAppScope() })
  }

  @AfterTest
  fun stop() = fixture.stop()

  private class FixtureResults(private val books: List<ResultBook>, override val seriesId: String? = null) : BookResults() {
    override val count get() = books.size
    override val locked get() = false

    override fun bookAt(index: Int) = books.getOrNull(index)

    override fun peek(index: Int) = books.getOrNull(index)

    override suspend fun reveal(index: Int) = Unit
  }

  private fun ComposeUiTest.open(results: BookResults, index: Int = 0) {
    startFixtureKoin()
    setContent { BookReaderPage(reader) }
    reader.open(results, index)
    waitForPages(results.peek(index)!!.book.id)
  }

  private fun ComposeUiTest.waitForPages(id: String) {
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) {
      id in booksAsked && onAllNodesWithContentDescription("Page 1 of 2").fetchSemanticsNodes().isNotEmpty() && reader.shown.value?.id == id
    }
    mainClock.advanceTimeBy(1_000, ignoreFrameDuration = true)
    waitForIdle()
  }

  private fun ComposeUiTest.key(key: Key) {
    onRoot().performKeyInput { pressKey(key) }
    mainClock.advanceTimeBy(1_000, ignoreFrameDuration = true)
    waitForIdle()
  }

  private fun ComposeUiTest.toEnd() {
    repeat(6) {
      if (onAllNodesWithText(FINISHED).fetchSemanticsNodes().isNotEmpty()) return
      key(Key.PageDown)
    }
  }

  private fun ComposeUiTest.nextVolumes() = onAllNodesWithContentDescription("$NEXT_VOLUME:", substring = true).fetchSemanticsNodes().size

  private fun ComposeUiTest.nextResults() = onAllNodesWithContentDescription("$NEXT_RESULT:", substring = true).fetchSemanticsNodes().size

  private val where get() = reader.session.value!!.let { it.book.id to it.index }

  @Test
  fun arrowsAndADMoveBetweenTheResults() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    open(FixtureResults(THREE.map { ResultBook(it) }))
    key(Key.DirectionLeft)
    assertEquals("b1" to 0, where)
    key(Key.DirectionRight)
    waitForPages("b2")
    assertEquals("b2" to 1, where)
    key(Key.D)
    waitForPages("b3")
    key(Key.DirectionRight)
    assertEquals("b3" to 2, where)
    key(Key.A)
    key(Key.DirectionLeft)
    waitForPages("b1")
    assertEquals("b1" to 0, where)
  }

  @Test
  fun sidewaysSwipesMoveBetweenTheResults() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    open(FixtureResults(THREE.map { ResultBook(it) }), index = 1)
    onRoot().performTouchInput { swipeLeft() }
    mainClock.advanceTimeBy(1_000)
    waitForPages("b3")
    assertEquals("b3" to 2, where)
    onRoot().performTouchInput { swipeRight() }
    mainClock.advanceTimeBy(1_000)
    waitForPages("b2")
    assertEquals("b2" to 1, where)
    assertEquals(1, booksAsked.count { it == "b2" })
    assertEquals(1, booksAsked.count { it == "b3" })
  }

  @Test
  fun aSeriesListsBookEndsWithTheNextVolumeWhichPagesToIt() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    open(FixtureResults(THREE.take(2).map { ResultBook(it, "s1") }, seriesId = "s1"))
    toEnd()
    onNodeWithText(FINISHED).assertExists()
    assertEquals(0, nextResults())
    onNodeWithContentDescription(nextVolumeLabel("Book two")).performClick()
    mainClock.advanceTimeBy(1_000)
    waitForPages("b2")
    assertEquals("b2" to 1, where)
    assertEquals(emptyList(), seriesAsked)
  }

  @Test
  fun aSeriesRowsBookContinuesIntoTheNextVolumeInPlace() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    open(FixtureResults(listOf(ResultBook(THREE[0], "s1"), ResultBook(THREE[2]))))
    toEnd()
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { onAllNodesWithContentDescription(nextVolumeLabel("Book two")).fetchSemanticsNodes().isNotEmpty() }
    onNodeWithContentDescription(nextResultLabel("Book three")).assertExists()
    onNodeWithContentDescription(nextVolumeLabel("Book two")).performClick()
    mainClock.advanceTimeBy(1_000)
    waitForPages("b2")
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { onAllNodesWithText("Book two").fetchSemanticsNodes().isNotEmpty() }
    assertEquals("b2" to 0, where, "the reader shows the next book, still at the series row")
    toEnd()
    assertEquals(0, nextVolumes())
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { onAllNodesWithContentDescription(nextResultLabel("Book three")).fetchSemanticsNodes().isNotEmpty() }
    onNodeWithContentDescription(nextResultLabel("Book three")).performClick()
    mainClock.advanceTimeBy(1_000)
    waitForPages("b3")
    assertEquals("b3" to 1, where)
  }

  @Test
  fun aBookNotInASeriesEndsWithTheNextResult() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    open(FixtureResults(THREE.map { ResultBook(it) }))
    toEnd()
    onNodeWithText(FINISHED).assertExists()
    assertEquals(0, nextVolumes())
    onNodeWithContentDescription(nextResultLabel("Book two")).performClick()
    mainClock.advanceTimeBy(1_000)
    waitForPages("b2")
    assertEquals("b2" to 1, where)
    assertEquals(emptyList(), seriesAsked)
  }

  @Test
  fun theLastResultEndsWithBackToBooks() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    open(FixtureResults(THREE.map { ResultBook(it) }), index = 2)
    toEnd()
    assertEquals(0, nextVolumes())
    assertEquals(0, nextResults())
    onNodeWithText(BACK_TO_BOOKS).performClick()
    mainClock.advanceTimeBy(2_000, ignoreFrameDuration = true)
    waitForIdle()
    assertEquals(null, reader.session.value, "Back to Books closes the reader")
  }

  private fun ComposeUiTest.shownPage(description: String): Rect =
    onAllNodesWithContentDescription(description).fetchSemanticsNodes().map { node ->
      val coordinates = node.layoutInfo.coordinates
      val size = coordinates.size
      Rect(coordinates.localToRoot(Offset.Zero), coordinates.localToRoot(Offset(size.width.toFloat(), size.height.toFloat())))
    }.minBy { abs(it.center.x - WIDTH / 2f) }

  @Test
  fun aDragDownTheStripScrollsItAndStaysOnTheBook() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    open(FixtureResults(THREE.map { ResultBook(it) }), index = 1)
    val before = shownPage("Page 1 of 2")
    onRoot().performTouchInput { swipe(center + Offset(20f, 150f), center - Offset(20f, 150f), durationMillis = 300) }
    mainClock.advanceTimeBy(1_000, ignoreFrameDuration = true)
    waitForIdle()
    assertEquals("b2" to 1, where)
    val after = shownPage("Page 1 of 2")
    assertTrue(after.top < before.top - 150f, "scrolled: ${before.top} → ${after.top}")
    assertEquals(before.left, after.left, 1f, "not moved sideways")
  }

  @Test
  fun aZoomedStripPansBeforeASwipeMovesOn() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    open(FixtureResults(THREE.map { ResultBook(it) }), index = 1)
    onRoot().performTouchInput {
      val c = center
      pinch(c - Offset(20f, 0f), c - Offset(200f, 0f), c + Offset(20f, 0f), c + Offset(200f, 0f))
    }
    mainClock.advanceTimeBy(1_000, ignoreFrameDuration = true)
    waitForIdle()
    assertEquals("b2" to 1, where, "a pinch isn't a swipe")
    val zoomed = shownPage("Page 1 of 2")
    onRoot().performTouchInput { swipe(center, center - Offset(150f, 0f), durationMillis = 300) }
    mainClock.advanceTimeBy(1_000, ignoreFrameDuration = true)
    waitForIdle()
    assertEquals("b2" to 1, where, "panned, not paged")
    assertTrue(shownPage("Page 1 of 2").left < zoomed.left - 100f, "panned left")
    repeat(4) {
      onRoot().performTouchInput { swipe(centerRight - Offset(20f, 0f), centerLeft + Offset(20f, 0f), durationMillis = 200) }
      mainClock.advanceTimeBy(1_000)
      waitForIdle()
    }
    assertEquals("b3" to 2, where)
  }

  @Test
  fun escClosesTheReader() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    open(FixtureResults(THREE.map { ResultBook(it) }))
    key(Key.DirectionRight)
    waitForPages("b2")
    key(Key.Escape)
    mainClock.advanceTimeBy(2_000, ignoreFrameDuration = true)
    waitForIdle()
    assertNull(reader.session.value)
    assertEquals(0, onAllNodesWithText("Book two").fetchSemanticsNodes().size)
  }

  private companion object {
    const val WIDTH = 600
    const val HEIGHT = 1000

    val THREE = listOf(
      BookDto(id = "b1", nameEn = "Book one", rating = "s", postCount = 2),
      BookDto(id = "b2", nameEn = "Book two", rating = "s", postCount = 2),
      BookDto(id = "b3", nameEn = "Book three", rating = "s", postCount = 2),
    )

    fun pageJson(id: String, sequence: Int) = """
      { "id": "$id", "md5": "md5-$id", "rating": "s", "status": "active", "sequence": $sequence,
        "file_type": "image/png", "width": 1000, "height": 1000, "sample_url": "https://fixture.invalid/$id.png" }
    """.trimIndent()

    fun bookJson(id: String): String {
      val book = THREE.first { it.id == id }
      return """
        { "id": "$id", "name_en": "${book.nameEn}", "rating": "s", "post_count": 2,
          "posts": [ ${pageJson("$id-0", 0)}, ${pageJson("$id-1", 1)} ] }
      """.trimIndent()
    }

    val SERIES_JSON = """
      { "data": { "series": { "id": "s1", "name_en": "Fixture series", "pool_count": 2, "books": [
        { "id": "b1", "name_en": "Book one", "rating": "s", "post_count": 2, "sequence": 1 },
        { "id": "b2", "name_en": "Book two", "rating": "s", "post_count": 2, "sequence": 2 }
      ] } } }
    """.trimIndent()
  }
}
