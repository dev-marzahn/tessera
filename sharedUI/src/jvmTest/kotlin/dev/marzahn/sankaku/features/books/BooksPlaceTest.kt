package dev.marzahn.sankaku.features.books

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyIsDefined
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.Density
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.github.panpf.zoomimage.util.setMainThreadChecker
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.LOGIN_BASE
import dev.marzahn.sankaku.api.RateLimiter
import dev.marzahn.sankaku.auth.AuthSession
import dev.marzahn.sankaku.auth.SignInResult
import dev.marzahn.sankaku.data.BooksPlace
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.shell.GridRefresh
import dev.marzahn.sankaku.tabs.FileTabStateStore
import dev.marzahn.sankaku.tabs.LocalTabEntry
import dev.marzahn.sankaku.tabs.TabEntry
import dev.marzahn.sankaku.tabs.TabState
import dev.marzahn.sankaku.tabs.TabsController
import dev.marzahn.sankaku.testing.OFF_THREAD_WAIT_TIMEOUT_MS
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.testing.awaitUntil
import dev.marzahn.sankaku.testing.testTokens
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.Volatile
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("books")
class BooksPlaceTest {
  private val reader = BookReader { _, _ -> }
  private val store = FileTabStateStore(InMemoryTextFile(null))
  private lateinit var tabs: TabsController
  private val asked = CopyOnWriteArrayList<Int>()
  private var shown by mutableStateOf<TabState?>(null)

  @Volatile
  private var pages: Map<Int, List<Int>> = (1..PAGES).associateWith { page -> booksOf(page) }

  @Volatile
  private var failing: Set<Int> = emptySet()

  @Volatile
  private var pageOneHasSeries = true

  @Volatile
  private var longTitles: Set<Int> = emptySet()

  private var fontScale = 1f

  private val fixture = TestKoin {
    MockEngine { request ->
      val path = request.url.encodedPath
      val reading = "order:reading" in request.url.parameters["tags"].orEmpty()
      val page = request.url.parameters["page"]?.toInt() ?: 1
      if (path == "/poolseriesv2" && !reading) asked += page
      val body = when {
        request.url.host == Url(LOGIN_BASE).host -> LOGIN_OK
        path.endsWith("/sso/token-exchange") -> EXCHANGED_TOKENS
        path == "/poolseriesv2" && reading -> READING_JSON
        path == "/poolseriesv2" && page in failing -> return@MockEngine respondError(HttpStatusCode.InternalServerError)
        path == "/poolseriesv2" ->
          listJson(pages[page].orEmpty(), withSeries = page == 1 && pageOneHasSeries, longTitles)
        path.startsWith("/pools/") -> bookJson(path.removePrefix("/pools/"))
        else -> """{ "meta": {}, "data": [] }"""
      }
      respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
    }
  }

  @AfterTest
  fun stop() = fixture.stop()

  private fun startFixture(signedIn: Boolean = false, restored: Boolean = true) {
    setMainThreadChecker { true }
    fixture.start(
      tokens = if (signedIn) testTokens() else null,
      overrides = {
        single { RateLimiter(limits = emptyMap()) }
        if (!restored) single(createdAtStart = true) { AuthSession(get(), get(), get()) }
      },
    )
  }

  private fun save(place: BooksPlace?) {
    val tabs = TabsController(store)
    tabs.open(ROUTE, background = false)
    tabs.activeTab.reportBooksPlace(ROUTE, place)
    store.save(tabs.saved())
  }

  private fun ComposeUiTest.launchApp(): TabState {
    tabs = TabsController(store)
    val tab = tabs.tabs.value.single { it.top == ROUTE }
    if (shown == null) {
      shown = tab
      setContent {
        val current = shown ?: return@setContent
        key(current) {
          CompositionLocalProvider(
            LocalTabEntry provides TabEntry(current, ENTRY),
            LocalViewModelStoreOwner provides remember { current.entryOwner(ENTRY) },
            LocalDensity provides Density(LocalDensity.current.density, fontScale),
          ) {
            Box {
              BookListScreen(ROUTE, reader = reader)
              BookReaderPage(reader)
            }
          }
        }
      }
    } else {
      runOnIdle { shown = tab }
    }
    return tab
  }

  private fun ComposeUiTest.openAt(place: BooksPlace?, signedIn: Boolean = false): TabState {
    startFixture(signedIn)
    save(place)
    return launchApp().also { awaitRows() }
  }

  private fun ComposeUiTest.settle() {
    mainClock.advanceTimeBy(1_000, ignoreFrameDuration = true)
    waitForIdle()
  }

  private fun ComposeUiTest.awaitRows() {
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { rows().isNotEmpty() }
    settle()
  }

  private fun ComposeUiTest.awaitAsked(page: Int) {
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { page in asked }
    settle()
  }

  private fun SemanticsNode.title(): String =
    config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text }
      .first { it.startsWith("Book ") || it == SERIES }
      .removeSuffix(LONG_TITLE_END)

  private fun ComposeUiTest.shownRows(): List<SemanticsNode> =
    onAllNodesWithTag(BOOK_ROW_TAG).fetchSemanticsNodes()
      .filter { it.layoutInfo.isPlaced && it.boundsInRoot.height > ABOVE_THE_LIST }

  private fun ComposeUiTest.rows(): List<Pair<String, Float>> =
    shownRows().map { it.title() to it.positionInRoot.y }.sortedBy { it.second }

  private fun ComposeUiTest.corners(): Map<String, Offset> = shownRows().associate { it.title() to it.positionInRoot }

  private fun ComposeUiTest.lines(): List<List<String>> =
    shownRows().groupBy { it.positionInRoot.y }.toSortedMap().values
      .map { line -> line.sortedBy { it.positionInRoot.x }.map { it.title() } }

  private fun ComposeUiTest.firstRow(): String = rows().first().first

  private fun ComposeUiTest.wheel(delta: Float) {
    onRoot().performMouseInput {
      moveTo(center)
      scroll(delta)
    }
    settle()
  }

  private fun ComposeUiTest.wheelUntil(delta: Float, reached: () -> Boolean) {
    repeat(MAX_WHEELS) {
      if (reached()) return
      awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { canScroll(delta) || (delta < 0f && firstRow() == SERIES) }
      wheel(delta)
    }
    assertTrue(reached(), "not reached: ${rows()}, asked $asked")
  }

  private fun ComposeUiTest.canScroll(delta: Float): Boolean {
    val list = hasScrollToIndexAction() and keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
    val range = onNode(list).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
    return if (delta < 0f) range.value() > 0f else range.value() < range.maxValue()
  }

  private fun ComposeUiTest.awaitRetry() {
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { onAllNodesWithText("Retry").fetchSemanticsNodes().isNotEmpty() }
    settle()
  }

  private fun ComposeUiTest.awaitReaderOpen() {
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) {
      onAllNodesWithContentDescription("Page 1 of 2").fetchSemanticsNodes().isNotEmpty()
    }
    settle()
  }

  private fun ComposeUiTest.closeReader() {
    press(Key.Escape)
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { reader.session.value == null }
    settle()
  }

  private fun ComposeUiTest.cursorRow(): String =
    onAllNodes(hasTestTag(BOOK_ROW_TAG) and isSelected()).fetchSemanticsNodes().single().title()

  private fun ComposeUiTest.shelfShown(): Boolean =
    onAllNodesWithTag(SHELF_TAG).fetchSemanticsNodes().any { it.boundsInRoot.height > 0f }

  private fun ComposeUiTest.press(key: Key) {
    onRoot().performKeyInput { pressKey(key) }
    settle()
  }

  private fun ComposeUiTest.pressWithShift(key: Key) {
    onRoot().performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(key) } }
    settle()
  }

  @Test
  fun aListScrolledToPageThreeOpensAtThatBookAskingOnlyForItsPage() =
    runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
      val tab = openAt(null)
      wheelUntil(10f) { rows().any { it.first == "Book 41" } }
      onNode(hasScrollToIndexAction()).performScrollToIndex(SERIES_ROWS + 49)
      settle()
      assertEquals("Book 50", firstRow())
      assertEquals(BooksPlace("book-b50", 3), tab.booksPlaceFor(ROUTE))
      store.save(tabs.saved())
      asked.clear()

      launchApp()
      awaitRows()

      assertEquals("Book 50", firstRow())
      assertEquals(listOf(3), asked.toList())
    }

  @Test
  fun fromItsPlaceTheListScrollsUpToTheSeriesAndDownPastThePlace() =
    runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
      pages = pages + (2 to booksOf(2) + booksOf(3).take(1))
      openAt(BooksPlace("book-b41", 3))
      awaitAsked(2)
      assertEquals("Book 41", firstRow(), "the page above didn't move the row")
      assertEquals(listOf(3, 2), asked.toList())

      val seen = mutableListOf<String>()
      wheelUntil(-20f) {
        seen += rows().map { it.first }
        assertEquals(rows().map { it.first }.distinct(), rows().map { it.first }, "a row twice")
        firstRow() == SERIES
      }
      assertEquals((1..40).map { "Book $it" }.toSet() + SERIES, seen.toSet() - (41..60).map { "Book $it" }.toSet())
      wheelUntil(20f) { rows().any { it.first == "Book 65" } }
    }

  @Test
  fun aPlaceAtTheEndOfItsPageIsTheFirstRowBeforeAndAfterThePageBelowArrives() =
    runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
      failing = setOf(4)
      val tab = openAt(BooksPlace("book-b59", 3))
      assertEquals("Book 59", firstRow())

      failing = emptySet()
      onNodeWithText("Retry").performClick()
      awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { rows().any { it.first == "Book 61" } }
      settle()
      assertEquals("Book 59", firstRow())
      assertEquals(BooksPlace("book-b59", 3), tab.booksPlaceFor(ROUTE))
      assertEquals(setOf(3, 4), asked.toSet())
    }

  @Test
  fun scrollingBelowAPlaceBeforeThePageBelowArrivesSkipsNoRow() =
    runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
      failing = setOf(4)
      openAt(BooksPlace("book-b60", 3))
      awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { onAllNodesWithText("Retry").fetchSemanticsNodes().isNotEmpty() }
      wheel(20f)

      failing = emptySet()
      onNodeWithText("Retry").performSemanticsAction(SemanticsActions.OnClick)
      awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { rows().size > 2 }
      settle()
      assertTrue(rows().any { it.first == "Book 61" }, "${rows()}")
    }

  @Test
  fun aPlaceAtTheEndOfTheLastPageLeavesNoRoomBelow() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    openAt(BooksPlace("book-b99", 5))
    awaitAsked(6)
    assertEquals("Book 100", rows().last().first)
    assertTrue(rows().size > 2, "the last rows fill the screen: ${rows()}")
  }

  @Test
  fun aPlaceWhoseBookMovedOpensAtTheTopOfItsPage() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    openAt(BooksPlace("book-b999", 3))
    assertEquals("Book 41", firstRow())
  }

  @Test
  fun aPlaceOnAnEmptyPageOpensAtPageOne() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    val tab = openAt(BooksPlace("book-b190", 10))
    assertEquals(SERIES, firstRow())
    assertEquals(listOf(10, 1), asked.toList())
    assertNull(tab.booksPlaceFor(ROUTE), "at the top there is no place")
  }

  @Test
  fun aPageThatFailsKeepsThePlaceAndRetryOpensThere() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    failing = setOf(3)
    startFixture()
    save(BooksPlace("book-b50", 3))
    val tab = launchApp()
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { onAllNodesWithText("Retry").fetchSemanticsNodes().isNotEmpty() }
    settle()
    assertEquals(BooksPlace("book-b50", 3), tab.booksPlaceFor(ROUTE))

    failing = emptySet()
    onNodeWithText("Retry").performClick()
    awaitRows()
    assertEquals("Book 50", firstRow())
    assertEquals(setOf(3), asked.toSet())
  }

  @Test
  fun aPageAboveThatFailsOffersRetryAndKeepsTheRows() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    failing = setOf(2)
    openAt(BooksPlace("book-b41", 3))
    awaitRetry()
    onNodeWithText("Retry").assertIsNotDisplayed()
    assertEquals("Book 41", firstRow())
    wheel(-5f)
    onNodeWithText("Retry").assertIsDisplayed()
    wheelUntil(5f) { firstRow() == "Book 43" }
    onNodeWithText("Retry").assertIsNotDisplayed()
    wheelUntil(-5f) { onNodeWithText("Retry").isDisplayed() }

    failing = emptySet()
    onNodeWithText("Retry").performClick()
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { onAllNodesWithText("Retry").fetchSemanticsNodes().isEmpty() }
    settle()
    assertEquals("Book 41", firstRow())
    wheelUntil(-1f) { firstRow() == "Book 40" }
  }

  @Test
  fun theSignInRestoredAtLaunchKeepsThePlaceAndSigningOutStartsFromPageOne() =
    runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
      startFixture(signedIn = true, restored = false)
      save(BooksPlace("book-b50", 3))
      val tab = launchApp()
      settle()
      assertEquals(emptyList(), asked.toList(), "nothing asked before the sign-in is restored")
      assertEquals(BooksPlace("book-b50", 3), tab.booksPlaceFor(ROUTE))

      runBlocking { fixture.get<AuthSession>().restore() }
      awaitRows()
      assertEquals("Book 50", firstRow())
      assertEquals(listOf(3), asked.toList())

      asked.clear()
      runBlocking { fixture.get<AuthSession>().signOut() }
      awaitAsked(1)
      assertEquals(1, asked.first())
    }

  @Test
  fun signingInStartsFromPageOne() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    startFixture(restored = false)
    save(BooksPlace("book-b50", 3))
    launchApp()
    runBlocking { fixture.get<AuthSession>().restore() }
    awaitRows()
    assertEquals("Book 50", firstRow())

    asked.clear()
    assertEquals(SignInResult.Ok, runBlocking { fixture.get<AuthSession>().signIn("tester", "password") })
    awaitAsked(1)
    assertEquals(1, asked.first())
  }

  @Test
  fun gOnlyStartsFromPageOne() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    openAt(BooksPlace("book-b50", 3), signedIn = true)
    asked.clear()
    runOnIdle { fixture.get<PrivacySettings>().setGOnly(true) }
    awaitAsked(1)
    assertEquals(1, asked.first())
  }

  @Test
  fun aRefreshStartsFromPageOneAndForgetsThePlace() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    val tab = openAt(BooksPlace("book-b50", 3))
    asked.clear()
    fixture.get<GridRefresh>().request()
    awaitAsked(1)
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { firstRow() == SERIES }
    settle()
    assertEquals(1, asked.first())
    assertNull(tab.booksPlaceFor(ROUTE))
  }

  @Test
  fun theShelfStaysAwayUntilTheListIsScrolledPastTheTopOfPageOne() =
    runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
      failing = setOf(2)
      openAt(BooksPlace("book-b41", 3), signedIn = true)
      awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { onAllNodesWithTag(SHELF_TAG).fetchSemanticsNodes().isNotEmpty() }
      settle()
      assertTrue(!shelfShown(), "opened at a place")
      repeat(3) { wheel(-5f) }
      assertTrue(!shelfShown(), "at the top of page 3, with pages above")

      failing = emptySet()
      onNodeWithText("Retry").performClick()
      awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { onAllNodesWithText("Retry").fetchSemanticsNodes().isEmpty() }
      wheelUntil(-20f) { shelfShown() }
      assertEquals(SERIES, firstRow())
      assertTrue(1 in asked)
    }

  @Test
  fun aPageOneOfOnlyRepeatsStillMakesItsPlaceTheTopOfTheList() =
    runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
      pages = pages + (1 to booksOf(2))
      pageOneHasSeries = false
      val tab = openAt(BooksPlace("book-b21", 2), signedIn = true)
      awaitAsked(1)
      awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { tab.booksPlaceFor(ROUTE) == null }
      assertEquals("Book 21", firstRow())

      wheel(-5f)
      assertTrue(shelfShown())
    }

  @Test
  fun aPageArrivingAboveKeepsTheCursorOnItsBookAndTheReaderOnIts() =
    runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
      failing = setOf(2)
      openAt(BooksPlace("book-b41", 3))
      awaitRetry()
      press(Key.S)
      press(Key.S)
      press(Key.Spacebar)
      awaitReaderOpen()
      assertEquals("b42" to 1, reader.session.value?.let { it.book.id to it.index })

      failing = emptySet()
      onAllNodesWithText("Retry")[0].performSemanticsAction(SemanticsActions.OnClick)
      awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { reader.session.value?.index == 21 }
      settle()
      assertEquals("b42", reader.session.value?.book?.id)

      repeat(2) { press(Key.DirectionLeft) }
      assertEquals("b40" to 19, reader.session.value?.let { it.book.id to it.index })
      assertEquals(setOf(3, 2), asked.toSet(), "page 1 isn't near anything shown")
      closeReader()
      assertEquals("Book 40", cursorRow())
    }

  @Test
  fun readingABookBeforeThePageBelowArrivesLeavesTheListWhereItWas() =
    runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
      failing = setOf(4)
      openAt(BooksPlace("book-b50", 3))
      onNodeWithText("Book 51").performClick()
      awaitReaderOpen()
      closeReader()
      assertEquals("Book 50", firstRow())
    }

  @Test
  fun steppingToTheLastRowBeforeThePageBelowArrivesDoesntScroll() =
    runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
      failing = setOf(4)
      openAt(BooksPlace("book-b58", 3))
      awaitRetry()
      listOf("Book 58", "Book 59", "Book 60", "Book 60").forEach { row ->
        press(Key.S)
        assertEquals(row, cursorRow())
        assertEquals("Book 58", firstRow())
      }
    }

  @Test
  fun steppingPastTheLoadedRowsShowsThePageThatFailedThere() =
    runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
      failing = setOf(2, 4)
      pages = pages + (3 to booksOf(3).take(8))
      openAt(BooksPlace("book-b41", 3))
      awaitRetry()
      press(Key.S)
      assertEquals("Book 41", cursorRow())
      onNodeWithText("Retry").assertIsNotDisplayed()

      press(Key.W)
      onNodeWithText("Retry").assertIsDisplayed()
      assertEquals("Book 41", cursorRow())

      repeat(7) { press(Key.S) }
      assertEquals("Book 48", cursorRow())
      awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { onAllNodesWithText("Retry").fetchSemanticsNodes().size == 2 }
      settle()
      assertEquals(0, retriesWhollyShown())

      press(Key.S)
      assertEquals(1, retriesWhollyShown())
      assertEquals("Book 48", cursorRow())
      assertEquals("Book 48", rows().last().first)
    }

  @Test
  fun oddPagesArrivingAboveInTwoColumnsMoveNoRowAndLeaveNoHalfEmpty() =
    runDesktopComposeUiTest(width = TWO_COLUMNS_WIDTH, height = HEIGHT) {
      pages = pages + ODD_PAGES
      failing = setOf(3, 2, 1)
      openAt(BooksPlace("book-b62", 4))
      assertEquals(setOf("Book 61", "Book 62"), lines().first().toSet(), "the place is in the first row")

      listOf(3, 2, 1).forEach { page ->
        wheelUntil(-5f) { page in asked }
        awaitRetry()
        val before = corners()
        failing = failing - page
        onAllNodesWithText("Retry")[0].performSemanticsAction(SemanticsActions.OnClick)
        awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { onAllNodesWithText("Retry").fetchSemanticsNodes().isEmpty() }
        settle()
        val after = corners()
        assertEquals(before, after.filterKeys { it in before }, "page $page arrived")
      }

      wheelUntil(-20f) { firstRow() == SERIES }
      val walked = mutableListOf<List<String>>()
      wheelUntil(20f) {
        walked += lines().filterNot { it in walked }
        walked.any { "Book 62" in it }
      }
      val toThePlace = walked.takeWhile { "Book 63" !in it }
      assertEquals(listOf(SERIES) + (1..62).filter { it != 40 && it != 60 }.map { "Book $it" }, toThePlace.flatten())
      assertEquals(WIDE_ROWS, toThePlace.filter { it.size == 1 }.flatten())
    }

  @Test
  fun stepsFromAWideRowGoToTheLeftColumnWhicheverRowIsTaller() =
    runDesktopComposeUiTest(width = TWO_COLUMNS_WIDTH, height = HEIGHT) {
      pages = pages + ODD_PAGES
      fontScale = 2f
      longTitles = setOf(58, 37, 15, 13)
      openAt(BooksPlace("book-b61", 4))
      press(Key.S)
      assertEquals("Book 61", cursorRow())

      stepsAroundAWideRow("Book 59", above = "Book 57" to "Book 58", below = "Book 61") { left, right -> left < right }
      stepsAroundAWideRow("Book 39", above = "Book 37" to "Book 38", below = "Book 41") { left, right -> left > right }
      stepsAroundAWideRow("Book 20", above = "Book 18" to "Book 19", below = "Book 21") { left, right -> left == right }

      press(Key.S)
      assertEquals("Book 20", cursorRow())
      pressWithShift(Key.W)
      assertEquals("Book 12", cursorRow())
      assertHeights("Book 12" to "Book 13") { left, right -> left < right }
    }

  private fun ComposeUiTest.stepsAroundAWideRow(
    wide: String,
    above: Pair<String, String>,
    below: String,
    heightsAre: (left: Int, right: Int) -> Boolean,
  ) {
    stepUpTo(wide)
    press(Key.A)
    assertEquals(wide, cursorRow())
    press(Key.D)
    assertEquals(wide, cursorRow())
    press(Key.S)
    assertEquals(below, cursorRow())
    press(Key.W)
    assertEquals(wide, cursorRow())
    press(Key.W)
    assertEquals(above.first, cursorRow())
    assertHeights(above, heightsAre)
  }

  private fun ComposeUiTest.assertHeights(
    line: Pair<String, String>,
    heightsAre: (left: Int, right: Int) -> Boolean,
  ) {
    val heights = onAllNodesWithTag(BOOK_ROW_TAG).fetchSemanticsNodes().associate { it.title() to it.size.height }
    assertTrue(heightsAre(heights.getValue(line.first), heights.getValue(line.second)), "$heights")
  }

  private fun ComposeUiTest.stepUpTo(row: String) {
    repeat(MAX_WHEELS) {
      if (cursorRow() == row) return
      awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { canScroll(-1f) }
      press(Key.W)
    }
    assertEquals(row, cursorRow())
  }

  private fun ComposeUiTest.retriesWhollyShown(): Int =
    onAllNodesWithText("Retry").fetchSemanticsNodes().count { retry ->
      retry.boundsInRoot.height > 0f && retry.boundsInRoot.height >= retry.size.height
    }

  private companion object {
    const val WIDTH = 600
    const val HEIGHT = 800
    const val ABOVE_THE_LIST = 12f
    const val PAGES = 5
    const val PAGE_SIZE = 20
    const val SERIES_ROWS = 1
    const val MAX_WHEELS = 80
    const val ENTRY = "books"
    const val SERIES = "Fixture series"
    const val TWO_COLUMNS_WIDTH = 1200
    val LONG_TITLE_END = " and the rest of its title".repeat(4)
    val ROUTE = Route.Books()

    val ODD_PAGES = mapOf(2 to booksOf(2).dropLast(1), 3 to booksOf(3).dropLast(1))
    val WIDE_ROWS = listOf("Book 20", "Book 39", "Book 59")

    fun booksOf(page: Int): List<Int> = ((page - 1) * PAGE_SIZE + 1..page * PAGE_SIZE).toList()

    fun bookItem(n: Int, titleEnd: String = "") =
      """{ "id": "b$n", "name_en": "Book $n$titleEnd", "rating": "s", "status": "active", "post_count": 2 }"""

    fun listJson(books: List<Int>, withSeries: Boolean, longTitles: Set<Int>): String {
      val series =
        """{ "id": "s1", "name_en": "$SERIES", "rating": "s", "poolCount": 3, "firstPool": ${bookItem(900)} }"""
      return """{ "series": { "data": [ ${if (withSeries) series else ""} ] },
        "pools": { "meta": {}, "data": [
          ${books.joinToString { bookItem(it, titleEnd = if (it in longTitles) LONG_TITLE_END else "") }}
        ] } }"""
    }

    const val LOGIN_OK = """{ "success": true, "access_token": "login-token", "refresh_token": "login-refresh",
      "token_type": "Bearer", "current_user": { "id": 42, "name": "tester" } }"""

    const val EXCHANGED_TOKENS = """{ "success": true, "access_token": "access", "access_token_ttl": 604800,
      "refresh_token": "refresh", "refresh_token_ttl": 7776000, "token_type": "Bearer",
      "current_user": { "id": "42", "name": "tester", "avatar_url": null, "mfa_method": 0 } }"""

    const val READING_JSON = """{ "series": { "data": [] }, "pools": { "meta": {}, "data": [
      { "id": "r1", "name_en": "Reading one", "rating": "s", "status": "active", "post_count": 3,
        "reading": { "current_page": 2, "sequence": 1, "percent": 67 } }
    ] } }"""

    fun bookJson(id: String): String {
      val posts = (0..1).joinToString { sequence ->
        """{ "id": "$id-$sequence", "md5": "md5-$id-$sequence", "rating": "s", "status": "active",
          "sequence": $sequence, "file_type": "image/png", "width": 1000, "height": 1000,
          "sample_url": "https://fixture.invalid/$id-$sequence.png" }"""
      }
      return """{ "id": "$id", "name_en": "Book ${id.drop(1)}", "rating": "s", "post_count": 2, "posts": [ $posts ] }"""
    }
  }
}
