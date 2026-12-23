package dev.marzahn.sankaku.features.books

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isSelected
import androidx.compose.runtime.CompositionLocalProvider
import dev.marzahn.sankaku.ui.components.KeyFocus
import dev.marzahn.sankaku.ui.components.LocalKeyFocus
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.withKeyDown
import com.github.panpf.zoomimage.util.setMainThreadChecker
import dev.marzahn.sankaku.Navigator
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.features.auth.SignInController
import dev.marzahn.sankaku.testing.TestKoin
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import org.junit.jupiter.api.Tag
import org.koin.core.context.GlobalContext
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import dev.marzahn.sankaku.testing.OFF_THREAD_WAIT_TIMEOUT_MS
import dev.marzahn.sankaku.testing.awaitUntil

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("books")
class BookListKeysTest {
  private val reader = BookReader { _, _ -> }
  private val keyFocus = KeyFocus()
  private val kept = mutableListOf<Route>()
  private val opened = mutableListOf<Route>()
  private val shellKeys = mutableListOf<Key>()
  private var listJson = LIST_JSON

  private val fixture = TestKoin(
    overrides = {
      single<Navigator> {
        object : Navigator {
          override fun goTo(route: Route) {
            opened += route
          }

          override fun goBack() = Unit

          override fun replaceTop(route: Route) = Unit

          override fun openInNewTab(route: Route): Int? = null.also { kept += route }
        }
      }
    },
  ) {
    MockEngine { request ->
      val path = request.url.encodedPath
      val body = when {
        path == "/poolseriesv2" -> if ((request.url.parameters["page"] ?: "1") == "1") listJson else EMPTY_LIST_JSON
        path == "/graphql" -> SERIES_JSON
        path.startsWith("/pools/") -> bookJson(path.removePrefix("/pools/"))
        else -> """{ "meta": {}, "data": [] }"""
      }
      respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
    }
  }

  private fun startFixtureKoin() {
    setMainThreadChecker { true }
    fixture.start()
  }

  @AfterTest
  fun stop() = fixture.stop()

  private fun ComposeUiTest.showList(series: Boolean = false) {
    startFixtureKoin()
    setContent {
      CompositionLocalProvider(LocalKeyFocus provides keyFocus) {
        Box(
          Modifier.onKeyEvent {
            if (it.type == KeyEventType.KeyDown) shellKeys += it.key
            false
          },
        ) {
          if (series) {
            BookSeriesScreen(Route.BookSeries("s1", "Fixture series"), reader = reader)
          } else {
            BookListScreen(Route.Books(), reader = reader)
          }
          BookReaderPage(reader)
        }
      }
    }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { onAllNodesWithTag(BOOK_ROW_TAG).fetchSemanticsNodes().size >= 3 }
    mainClock.advanceTimeBy(1_000)
    waitForIdle()
  }

  private fun ComposeUiTest.key(key: Key, shift: Boolean = false) {
    onRoot().performKeyInput { if (shift) withKeyDown(Key.ShiftLeft) { pressKey(key) } else pressKey(key) }
    mainClock.advanceTimeBy(1_000, ignoreFrameDuration = true)
    waitForIdle()
  }

  private fun ComposeUiTest.cursorRow(): String? =
    onAllNodes(hasTestTag(BOOK_ROW_TAG) and isSelected()).fetchSemanticsNodes().singleOrNull()?.let { node ->
      node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text }.first { it.startsWith("Book ") }
    }

  private fun ComposeUiTest.focusedRow(): String? =
    onAllNodes(hasTestTag(BOOK_ROW_TAG) and isFocused()).fetchSemanticsNodes().singleOrNull()?.let { node ->
      node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text }.first { it.startsWith("Book ") }
    }

  private fun ComposeUiTest.selection(): String? {
    val cursor = cursorRow()
    focusedRow()?.let { assertEquals(cursor, it, "focus and the cursor's ring are on different rows") }
    return cursor
  }

  private fun ComposeUiTest.waitForPages(id: String) {
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) {
      onAllNodesWithContentDescription("Page 1 of 2").fetchSemanticsNodes().isNotEmpty() && reader.shown.value?.id == id
    }
    mainClock.advanceTimeBy(1_000, ignoreFrameDuration = true)
    waitForIdle()
  }

  @Test
  fun wasdMoveTheCursorOverTheRows() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    showList()
    assertNull(cursorRow(), "no cursor before a key")
    key(Key.S)
    assertEquals("Book 1", cursorRow(), "the first press shows it on the first row")
    key(Key.S)
    key(Key.S)
    assertEquals("Book 3", cursorRow())
    key(Key.W)
    assertEquals("Book 2", cursorRow())
    key(Key.D)
    assertEquals("Book 2", cursorRow())
    key(Key.S, shift = true)
    val jumped = cursorRow()!!.removePrefix("Book ").toInt()
    assertTrue(jumped >= 5, "a screen down: Book $jumped")
    key(Key.W, shift = true)
    assertTrue(cursorRow()!!.removePrefix("Book ").toInt() < jumped)
  }

  @Test
  fun tabOntoARowPutsTheCursorThereAndSpaceOpensIt() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    showList()
    repeat(10) { if (focusedRow() == null) key(Key.Tab) }
    assertEquals("Book 1", selection(), "Tab onto a row takes the cursor")
    assertEquals("Book 1", focusedRow())
    key(Key.Tab)
    assertEquals("Book 1", selection())
    key(Key.Tab)
    assertEquals("Book 2", selection())
    assertEquals("Book 2", focusedRow())
    key(Key.Tab, shift = true)
    key(Key.Tab, shift = true)
    assertEquals("Book 1", selection(), "Shift-Tab takes it back")
    key(Key.Tab)
    key(Key.Tab)
    key(Key.Spacebar)
    waitForPages("b2")
  }

  @Test
  fun wasdMovesTheFocusWithTheCursorAndTabGoesOnFromIt() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    showList()
    key(Key.S)
    key(Key.S)
    key(Key.S)
    assertEquals("Book 3", selection())
    assertEquals("Book 3", focusedRow(), "the cursor took the focus with it")
    key(Key.Tab)
    key(Key.Tab)
    assertEquals("Book 4", selection(), "Tab goes on from the cursor's row")
    key(Key.Spacebar)
    waitForPages("b4")
    key(Key.Escape)
    mainClock.advanceTimeBy(2_000, ignoreFrameDuration = true)
    waitForIdle()
    assertEquals("Book 4", selection())
    assertEquals("Book 4", focusedRow(), "closing the reader gives the focus back to the cursor's row")
    runOnIdle { keyFocus.returnToContent() }
    mainClock.advanceTimeBy(1_000, ignoreFrameDuration = true)
    waitForIdle()
    assertEquals("Book 4", focusedRow())
  }

  @Test
  fun spaceOnARowsHeartIsTheHeartsNotTheRows() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    showList()
    repeat(10) { if (focusedRow() == null) key(Key.Tab) }
    assertEquals("Book 1", focusedRow())
    key(Key.Tab)
    assertNull(focusedRow())
    assertEquals("Book 1", selection())
    key(Key.Spacebar)
    assertTrue(GlobalContext.get().get<SignInController>().isOpen.value, "Space didn't reach the ♡")
    assertNull(reader.session.value, "Space on the ♡ opened the book")
  }

  @Test
  fun keysComingBackLeaveAScrolledAwayCursorRowUnfocused() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    showList()
    key(Key.S)
    assertEquals("Book 1", focusedRow())
    onNode(hasScrollToIndexAction()).performScrollToIndex(8)
    mainClock.advanceTimeBy(1_000, ignoreFrameDuration = true)
    waitForIdle()
    runOnIdle { keyFocus.returnToContent() }
    mainClock.advanceTimeBy(1_000, ignoreFrameDuration = true)
    waitForIdle()
    onNode(hasScrollToIndexAction()).performScrollToIndex(0)
    mainClock.advanceTimeBy(1_000, ignoreFrameDuration = true)
    waitForIdle()
    assertNull(focusedRow(), "a stale request took the focus when the row came back")
  }

  @Test
  fun twoColumnsMoveSideways() = runDesktopComposeUiTest(width = 1200, height = HEIGHT) {
    showList()
    key(Key.S)
    assertEquals("Book 1", cursorRow())
    key(Key.D)
    assertEquals("Book 2", cursorRow())
    key(Key.S)
    assertEquals("Book 4", cursorRow())
    key(Key.A)
    assertEquals("Book 3", cursorRow())
  }

  @Test
  fun spaceOpensTheReaderAndEscGivesTheKeysBackOnTheBookItClosedOn() = runDesktopComposeUiTest(
    width = WIDTH,
    height = HEIGHT,
  ) {
    showList()
    key(Key.S)
    key(Key.S)
    key(Key.Spacebar)
    waitForPages("b2")
    assertEquals(1, reader.session.value?.index)
    key(Key.D)
    waitForPages("b3")
    key(Key.Escape)
    mainClock.advanceTimeBy(2_000, ignoreFrameDuration = true)
    waitForIdle()
    assertNull(reader.session.value)
    assertEquals("Book 3", cursorRow())
    key(Key.S)
    assertEquals("Book 4", cursorRow())
    shellKeys.clear()
    key(Key.X)
    key(Key.Z)
    key(Key.Slash)
    key(Key.D, shift = true)
    key(Key.A, shift = true)
    assertEquals(listOf(Key.X, Key.Z, Key.Slash, Key.D, Key.A), shellKeys.filterNot { it == Key.ShiftLeft })
    assertEquals("Book 4", cursorRow(), "Shift+A/D are the shell's tab steps, not cursor moves")
  }

  @Test
  fun fOnASeriesRowIsTheShells() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    listJson = """{ "series": { "data": [ { "id": "s1", "name_en": "Book series", "rating": "s", "poolCount": 3,
      "firstPool": ${bookItem(9)} } ] }, "pools": { "meta": {}, "data": [ ${(1..3).joinToString { bookItem(it) }} ] } }"""
    showList()
    key(Key.S)
    assertEquals("Book series", cursorRow())
    shellKeys.clear()
    key(Key.F)
    assertEquals(listOf(Key.F), shellKeys)
    val signIn = GlobalContext.get().get<SignInController>()
    assertFalse(signIn.isOpen.value)
    key(Key.S)
    shellKeys.clear()
    key(Key.F)
    assertEquals(emptyList(), shellKeys)
    assertTrue(signIn.isOpen.value)
  }

  @OptIn(InternalComposeUiApi::class)
  @Test
  fun aHeldSpaceOpensOnce() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    listJson = """{ "series": { "data": [ { "id": "s1", "name_en": "Book series", "rating": "s", "poolCount": 3,
      "firstPool": ${bookItem(9)} } ] }, "pools": { "meta": {}, "data": [ ${(1..3).joinToString { bookItem(it) }} ] } }"""
    showList()
    key(Key.S)
    val scene = (this as SkikoComposeUiTest).scene
    listOf(KeyEventType.KeyDown, KeyEventType.KeyDown, KeyEventType.KeyDown, KeyEventType.KeyUp).forEach { type ->
      runOnIdle { scene.sendKeyEvent(KeyEvent(Key.Spacebar, type)) }
    }
    waitForIdle()
    assertEquals(1, opened.size, "held, Space opens once")
    key(Key.Spacebar)
    assertEquals(2, opened.size)
  }

  @OptIn(InternalComposeUiApi::class)
  @Test
  fun aHeldSpaceOpensTheReaderWithoutPagingThroughIt() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    showList()
    key(Key.S)
    val scene = (this as SkikoComposeUiTest).scene
    repeat(4) { runOnIdle { scene.sendKeyEvent(KeyEvent(Key.Spacebar, KeyEventType.KeyDown)) } }
    mainClock.advanceTimeBy(1_000, ignoreFrameDuration = true)
    waitForIdle()
    assertNull(reader.session.value, "not open while Space is down")
    runOnIdle { scene.sendKeyEvent(KeyEvent(Key.Spacebar, KeyEventType.KeyUp)) }
    waitForPages("b1")
    assertEquals(0, reader.session.value?.index)
    val top = shownPageTop()
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) {
      onAllNodes(isFocused() and SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle))
        .fetchSemanticsNodes()
        .isNotEmpty()
    }
    key(Key.Spacebar)
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { shownPageTopOrNull().let { it == null || it < top - 100f } }
  }

  @OptIn(InternalComposeUiApi::class)
  @Test
  fun aMoveWhileSpaceIsDownCancelsTheOpen() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    showList()
    key(Key.S)
    val scene = (this as SkikoComposeUiTest).scene
    runOnIdle { scene.sendKeyEvent(KeyEvent(Key.Spacebar, KeyEventType.KeyDown)) }
    key(Key.S)
    assertEquals("Book 2", cursorRow())
    runOnIdle { scene.sendKeyEvent(KeyEvent(Key.Spacebar, KeyEventType.KeyUp)) }
    mainClock.advanceTimeBy(1_000, ignoreFrameDuration = true)
    waitForIdle()
    assertNull(reader.session.value, "Space went down on another row: nothing opens")
  }

  private fun ComposeUiTest.shownPageTop(): Float = shownPageTopOrNull()!!

  private fun ComposeUiTest.shownPageTopOrNull(): Float? =
    onAllNodesWithContentDescription("Page 1 of 2").fetchSemanticsNodes().map { node ->
      node.layoutInfo.coordinates.localToRoot(Offset.Zero)
    }.filter { abs(it.x) < WIDTH / 2f }.minByOrNull { abs(it.x) }?.y

  @Test
  fun aCursorScrolledAwayComesBackOnTheFirstShownRow() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    showList()
    key(Key.S)
    assertEquals("Book 1", cursorRow())
    onNode(hasScrollToIndexAction()).performScrollToIndex(6)
    mainClock.advanceTimeBy(1_000, ignoreFrameDuration = true)
    waitForIdle()
    key(Key.S)
    val shown = cursorRow()!!.removePrefix("Book ").toInt()
    assertTrue(shown > 3, "on a row in view: Book $shown")
    val row = onAllNodes(hasTestTag(BOOK_ROW_TAG) and isSelected())[0].getBoundsInRoot()
    assertTrue(row.top >= 0.dp && row.bottom <= HEIGHT.dp, "wholly in view: $row")
  }

  @Test
  fun aSeriesRowsHaveTheCursorToo() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    showList(series = true)
    key(Key.S)
    key(Key.S)
    assertEquals("Book 2", cursorRow())
    key(Key.E)
    assertEquals(listOf("b2"), kept.map { (it as Route.Book).id })
    key(Key.Spacebar)
    waitForPages("b2")
    key(Key.D)
    waitForPages("b3")
    key(Key.Escape)
    mainClock.advanceTimeBy(2_000, ignoreFrameDuration = true)
    waitForIdle()
    assertNull(reader.session.value)
    assertEquals("Book 3", cursorRow())
    key(Key.W)
    assertEquals("Book 2", cursorRow())
  }

  @Test
  fun eKeepsTheBookAndFFavouritesIt() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    showList()
    key(Key.E)
    assertEquals(emptyList(), kept)
    key(Key.S)
    key(Key.S)
    key(Key.E)
    assertEquals(listOf("b2"), kept.map { (it as Route.Book).id })
    assertEquals("Book 2", cursorRow(), "the cursor stays")
    key(Key.F)
    assertTrue(GlobalContext.get().get<SignInController>().isOpen.value)
  }

  private companion object {
    const val WIDTH = 600
    const val HEIGHT = 800
    const val BOOKS = 12

    fun bookItem(n: Int) =
      """{ "id": "b$n", "name_en": "Book $n", "rating": "s", "status": "active", "post_count": 2 }"""

    val LIST_JSON =
      """{ "series": { "data": [] }, "pools": { "meta": {}, "data": [ """ +
        """${(1..BOOKS).joinToString { bookItem(it) }} ] } }"""
    const val EMPTY_LIST_JSON = """{ "series": { "data": [] }, "pools": { "meta": {}, "data": [] } }"""

    val SERIES_JSON = """
      { "data": { "series": { "id": "s1", "name_en": "Fixture series", "pool_count": 3, "books": [
        ${(1..3).joinToString { """{ "id": "b$it", "name_en": "Book $it", "rating": "s", "post_count": 2, "sequence": $it }""" }}
      ] } } }
    """.trimIndent()

    fun pageJson(id: String, sequence: Int) = """
      { "id": "$id", "md5": "md5-$id", "rating": "s", "status": "active", "sequence": $sequence,
        "file_type": "image/png", "width": 1000, "height": 1000, "sample_url": "https://fixture.invalid/$id.png" }
    """.trimIndent()

    fun bookJson(id: String): String = """
      { "id": "$id", "name_en": "Book ${id.removePrefix("b")}", "rating": "s", "post_count": 2,
        "posts": [ ${pageJson("$id-0", 0)}, ${pageJson("$id-1", 1)} ] }
    """.trimIndent()
  }
}
