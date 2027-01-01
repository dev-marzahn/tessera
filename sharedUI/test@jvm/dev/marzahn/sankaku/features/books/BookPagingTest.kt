package dev.marzahn.sankaku.features.books

import androidx.compose.animation.core.snap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.click
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.tabs.ClosedTabUndo
import dev.marzahn.sankaku.tabs.LocalQueueSwipe
import dev.marzahn.sankaku.tabs.MoveRules
import dev.marzahn.sankaku.tabs.QueueSwipeHost
import dev.marzahn.sankaku.tabs.QueueSwipeState
import dev.marzahn.sankaku.tabs.SwipeWays
import dev.marzahn.sankaku.tabs.TabId
import dev.marzahn.sankaku.tabs.TabsController
import dev.marzahn.sankaku.tabs.UpNextCard
import dev.marzahn.sankaku.tabs.bookSeenId
import dev.marzahn.sankaku.tabs.noUpNext
import dev.marzahn.sankaku.tabs.queueSwipe
import dev.marzahn.sankaku.tabs.rememberQueueSwipeState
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
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import com.github.panpf.zoomimage.util.setMainThreadChecker
import dev.marzahn.sankaku.api.dto.BookDto
import dev.marzahn.sankaku.testing.TestKoin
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
import dev.marzahn.sankaku.testing.PHONE_WIDTH
import dev.marzahn.sankaku.testing.TimedSwipe
import dev.marzahn.sankaku.testing.awaitUntil
import dev.marzahn.sankaku.testing.mockEngine
import dev.marzahn.sankaku.testing.play
import dev.marzahn.sankaku.testing.unconfinedAppScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.TestScope
import java.util.Collections

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("books")
class BookPagingTest {
  private val placesSent = mutableListOf<String>()
  private val reader = BookReader { id, _ -> placesSent += id }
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
    fixture.start(
      overrides = {
        unconfinedAppScope()
        single { reader }
      },
    )
  }

  @AfterTest
  fun stop() = fixture.stop()

  private class FixtureResults(
    books: List<ResultBook>,
    override val seriesId: String? = null,
    moreComing: Boolean = false,
  ) : BookResults() {
    private var books by mutableStateOf(books)
    var revealed: Int? = null
      private set

    override var moreComingAbove by mutableStateOf(moreComing)
      private set
    override var moreComingBelow by mutableStateOf(moreComing)
      private set

    override val count get() = books.size
    override val locked get() = false

    override fun bookAt(index: Int) = books.getOrNull(index)

    override fun peek(index: Int) = books.getOrNull(index)

    override suspend fun reveal(index: Int) {
      revealed = index
    }

    fun pagesArrive(above: ResultBook, below: ResultBook) {
      books = listOf(above) + books + below
      pagesFail()
    }

    fun pagesFail() {
      moreComingAbove = false
      moreComingBelow = false
    }
  }

  private fun ComposeUiTest.open(
    results: BookResults,
    index: Int = 0,
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    queueSwipe: QueueSwipeState? = null,
  ) {
    startFixtureKoin()
    setContent {
      CompositionLocalProvider(LocalLayoutDirection provides layoutDirection, LocalQueueSwipe provides queueSwipe) {
        BookReaderPage(reader, over = TabId("books"))
      }
    }
    reader.open(results, index)
    waitForPages(results.peek(index)!!.book.id)
  }

  private fun ComposeUiTest.waitForPages(id: String) {
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) {
      id in booksAsked &&
        onAllNodesWithContentDescription("Page 1 of 2").fetchSemanticsNodes().isNotEmpty() &&
        reader.shown.value?.id == id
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

  private fun ComposeUiTest.nextVolumes() =
    onAllNodesWithContentDescription("$NEXT_VOLUME:", substring = true).fetchSemanticsNodes().size

  private fun ComposeUiTest.nextResults() =
    onAllNodesWithContentDescription("$NEXT_RESULT:", substring = true).fetchSemanticsNodes().size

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

  private fun assertSwipesLandWhereTheFingerWent(
    layoutDirection: LayoutDirection,
    swipeOn: (TimedSwipe) -> TimedSwipe,
  ) = runDesktopComposeUiTest(width = PHONE_WIDTH, height = HEIGHT) {
    open(FixtureResults(THREE.map { ResultBook(it) }), layoutDirection = layoutDirection)

    touch { play(swipeOn(TimedSwipe.TurnsBackPastHalf)) }
    assertEquals("b1" to 0, where, "a finger that turned back")

    touch { play(swipeOn(TimedSwipe.SlowsShortOfHalf)) }
    assertEquals("b1" to 0, where, "a swipe that slowed short of half")

    touch { play(swipeOn(TimedSwipe.SlowsPastHalf)) }
    waitForPages("b2")
    assertEquals("b2" to 1, where, "a swipe that slowed past half")

    touch { play(swipeOn(TimedSwipe.FlickShortOfHalf)) }
    waitForPages("b3")
    assertEquals("b3" to 2, where, "a flick short of half")
  }

  @Test
  fun swipesLandWhereTheFingerWent() = assertSwipesLandWhereTheFingerWent(LayoutDirection.Ltr) { it }

  @Test
  fun swipesLandWhereTheFingerWentRightToLeft() =
    assertSwipesLandWhereTheFingerWent(LayoutDirection.Rtl) { it.mirrored() }

  @Test
  fun closingBeforeASwipeComesToRestLeavesTheListAtTheBookLeft() = runDesktopComposeUiTest(
    width = PHONE_WIDTH,
    height = HEIGHT,
  ) {
    val results = FixtureResults(THREE.map { ResultBook(it) })
    open(results)

    mainClock.autoAdvance = false
    onRoot().performTouchInput { play(TimedSwipe.SlowsPastHalf) }
    mainClock.advanceTimeByFrame()
    assertEquals("b1" to 0, where, "the swipe is still settling")
    onRoot().performKeyInput { pressKey(Key.Escape) }
    mainClock.autoAdvance = true
    mainClock.advanceTimeBy(2_000, ignoreFrameDuration = true)
    waitForIdle()

    assertNull(reader.session.value)
    assertEquals(0, results.revealed)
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
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) {
      onAllNodesWithContentDescription(nextVolumeLabel("Book two")).fetchSemanticsNodes().isNotEmpty()
    }
    onNodeWithContentDescription(nextResultLabel("Book three")).assertExists()
    onNodeWithContentDescription(nextVolumeLabel("Book two")).performClick()
    mainClock.advanceTimeBy(1_000)
    waitForPages("b2")
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { onAllNodesWithText("Book two").fetchSemanticsNodes().isNotEmpty() }
    assertEquals("b2" to 0, where, "the reader shows the next book, still at the series row")
    toEnd()
    assertEquals(0, nextVolumes())
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) {
      onAllNodesWithContentDescription(nextResultLabel("Book three")).fetchSemanticsNodes().isNotEmpty()
    }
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
      Rect(
        coordinates.localToRoot(Offset.Zero),
        coordinates.localToRoot(Offset(size.width.toFloat(), size.height.toFloat())),
      )
    }.minBy { abs(it.center.x - WIDTH / 2f) }

  private fun ComposeUiTest.firstPagesFromLeftToRight(): List<Float> =
    onAllNodesWithContentDescription("Page 1 of 2").fetchSemanticsNodes()
      .map { it.layoutInfo.coordinates.localToRoot(Offset.Zero).x }
      .sorted()

  @Test
  fun aQueueSwipeMovesTheOpenBookAndLeavesItsNeighboursOutOfTheWindow() = runDesktopComposeUiTest(
    width = WIDTH,
    height = HEIGHT,
  ) {
    val swipe = QueueSwipeState(TestScope(), snap()) { true }.apply {
      ways = SwipeWays.Both
      this.width = WIDTH
    }
    open(FixtureResults(THREE.map { ResultBook(it) }), index = 1, queueSwipe = swipe)
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { firstPagesFromLeftToRight().size == THREE.size }
    val (previous, open, next) = firstPagesFromLeftToRight()

    for (offset in listOf(-WIDTH / 2f, WIDTH / 2f)) {
      runOnIdle {
        swipe.start()
        swipe.dragBy(offset - swipe.offset)
      }
      waitForIdle()
      assertEquals(listOf(previous, open + offset, next), firstPagesFromLeftToRight())
    }
  }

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
      onRoot().performTouchInput {
        swipe(centerRight - Offset(20f, 0f), centerLeft + Offset(20f, 0f), durationMillis = 200)
      }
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

  private val tabs = TabsController(moveRules = MoveRules.Path)
  private val upNext = noUpNext(tabs)
  private var tapsUnderTheReader = 0

  private val itemShown: String get() = tabs.activeTab.title

  private fun ComposeUiTest.showBooksInTheQueue(
    browseBefore: Boolean = true,
    catAfter: Boolean = true,
    list: @Composable () -> Unit = {},
  ): String {
    val browse = tabs.activeTab
    tabs.open(Route.Books(emptyList()), background = true)
    val books = tabs.tabs.value.last()
    if (catAfter) tabs.open(Route.Grid(listOf("cat")), background = true)
    tabs.activate(books.id)
    if (!browseBefore) tabs.close(browse.id)
    showTheQueue(list)
    return books.title
  }

  private fun ComposeUiTest.showTheQueue(list: @Composable () -> Unit) {
    startFixtureKoin()
    setContent {
      val activeId by tabs.active.collectAsState()
      val tabList by tabs.tabs.collectAsState()
      val active = tabList.first { it.id == activeId }
      val undo = remember { ClosedTabUndo(tabs) }
      val swipe = rememberQueueSwipeState(tabs, upNext, undo) { reader.close() }
      CompositionLocalProvider(LocalQueueSwipe provides swipe) {
        Box(Modifier.fillMaxSize()) {
          list()
          QueueSwipeHost(
            active,
            tabs = tabs,
            upNext = upNext,
            undo = undo,
            state = swipe,
            preload = { _, _ -> emptyMap() },
            content = {
              Box(
                Modifier
                  .fillMaxSize()
                  .queueSwipe(enabled = true, from = active.id)
                  .clickable { tapsUnderTheReader++ },
              )
            },
          )
          BookReaderPage(reader, over = active.id)
        }
      }
    }
  }

  private fun ComposeUiTest.openOverTheQueue(results: BookResults, index: Int) {
    runOnIdle { reader.open(results, index) }
    waitForPages(results.peek(index)!!.book.id)
  }

  private fun ComposeUiTest.touch(gesture: TouchInjectionScope.() -> Unit) {
    onRoot().performTouchInput(gesture)
    mainClock.advanceTimeBy(1_000)
    waitForIdle()
  }

  @Test
  fun pastTheLastResultASwipeClosesTheBookOnTheNextQueueItem() = runDesktopComposeUiTest(
    width = WIDTH,
    height = HEIGHT,
  ) {
    val books = showBooksInTheQueue()
    val results = FixtureResults(THREE.map { ResultBook(it) })
    openOverTheQueue(results, index = 2)
    key(Key.PageDown)

    touch { swipeLeft() }

    assertEquals("Cat", itemShown)
    assertNull(reader.session.value)
    assertEquals(listOf("b3"), placesSent)
    assertTrue(fixture.get<SeenStore>().isSeen(bookSeenId("b3")))
    assertEquals(2, results.revealed, "the list was left at the book's row")

    touch { click() }
    assertEquals(1, tapsUnderTheReader)
    touch { swipeRight() }
    assertEquals(books, itemShown)
    assertNull(reader.session.value, "swiping back shows the list")
  }

  @Test
  fun aSwipePastTheLastResultAtTheEndOfTheQueueShowsItsCard() = runDesktopComposeUiTest(
    width = WIDTH,
    height = HEIGHT,
  ) {
    val books = showBooksInTheQueue(catAfter = false)
    openOverTheQueue(FixtureResults(THREE.map { ResultBook(it) }), index = 2)

    touch { swipeLeft() }

    assertEquals(UpNextCard.End, upNext.card)
    assertEquals(books, itemShown)
    assertNull(reader.session.value)
  }

  @Test
  fun aSingleResultIsLeftBothWays() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    showBooksInTheQueue()
    val books = tabs.activeTab
    val single = FixtureResults(listOf(ResultBook(THREE[0])))
    openOverTheQueue(single, index = 0)
    touch { swipeRight() }
    assertEquals("Browse", itemShown)
    assertNull(reader.session.value)

    runOnIdle { tabs.activate(books.id) }
    openOverTheQueue(single, index = 0)
    touch { swipeLeft() }
    assertEquals("Cat", itemShown)
  }

  private fun ComposeUiTest.assertLeftPastBothEnds(results: BookResults) {
    val books = tabs.activeTab
    val list = books.top
    openOverTheQueue(results, index = 0)
    touch { swipeRight() }
    assertEquals("Browse", itemShown)
    assertNull(reader.session.value)

    runOnIdle { tabs.activate(books.id) }
    openOverTheQueue(results, index = results.count - 1)
    touch { swipeLeft() }
    assertEquals("Cat", itemShown)
    assertNull(reader.session.value)

    touch { swipeRight() }
    assertEquals(books.id, tabs.activeTab.id)
    assertEquals(list, tabs.activeTab.top)
    assertNull(reader.session.value)
  }

  @Test
  fun pastTheEndsOfASeriesListTheQueueMovesAndTheSeriesStaysOpen() = runDesktopComposeUiTest(
    width = WIDTH,
    height = HEIGHT,
  ) {
    val grid = LazyGridState()
    showBooksInTheQueue {
      LazyVerticalGrid(GridCells.Fixed(1), state = grid) { items(THREE.size) { Box(Modifier.size(100.dp)) } }
    }
    runOnIdle { tabs.activeTab.backStack += Route.BookSeries("s1", "Fixture series") }

    assertLeftPastBothEnds(SeriesBookResults(THREE, seriesId = "s1", grid) { false })
  }

  @Test
  fun pastTheEndsOfTheContinueReadingShelfTheQueueMoves() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    val row = LazyListState()
    showBooksInTheQueue {
      LazyRow(state = row) { items(THREE.size) { Box(Modifier.size(100.dp)) } }
    }

    assertLeftPastBothEnds(ShelfResults(row) { false }.also { it.books = THREE })
  }

  @Test
  fun aSwipeBackWithNoItemBeforeStaysOnTheBook() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    val books = showBooksInTheQueue(browseBefore = false)
    openOverTheQueue(FixtureResults(THREE.map { ResultBook(it) }), index = 0)

    touch { swipeRight() }

    assertEquals(books, itemShown)
    assertEquals("b1" to 0, where)
  }

  @Test
  fun betweenTwoResultsTheQueueStaysAndAShortSlowDragPastTheLastSpringsBack() = runDesktopComposeUiTest(
    width = WIDTH,
    height = HEIGHT,
  ) {
    val books = showBooksInTheQueue()
    openOverTheQueue(FixtureResults(THREE.map { ResultBook(it) }), index = 1)

    touch { swipeLeft() }
    waitForPages("b3")
    assertEquals("b3" to 2, where)
    assertEquals(books, itemShown)

    touch { swipe(center, center - Offset(150f, 0f), durationMillis = 3000) }
    assertEquals("b3" to 2, where)
    assertEquals(books, itemShown)
  }

  @Test
  fun aSwipeTowardsAPageStillLoadingWaitsForItsBook() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    val books = showBooksInTheQueue()
    val results = FixtureResults(listOf(ResultBook(THREE[1])), moreComing = true)
    openOverTheQueue(results, index = 0)

    touch { swipeLeft() }
    touch { swipeRight() }
    assertEquals("b2" to 0, where)
    assertEquals(books, itemShown)

    runOnIdle { results.pagesArrive(above = ResultBook(THREE[0]), below = ResultBook(THREE[2])) }
    waitForIdle()
    touch { swipeLeft() }
    waitForPages("b3")
    assertEquals(books, itemShown)
  }

  @Test
  fun aSwipeTowardsAPageThatFailedMovesTheQueue() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    showBooksInTheQueue()
    val results = FixtureResults(listOf(ResultBook(THREE[1])), moreComing = true)
    openOverTheQueue(results, index = 0)
    runOnIdle { results.pagesFail() }

    touch { swipeLeft() }

    assertEquals("Cat", itemShown)
  }

  @Test
  fun panningAZoomedStripOrScrollingItNeverMovesTheQueue() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    val books = showBooksInTheQueue()
    openOverTheQueue(FixtureResults(listOf(ResultBook(THREE[0]))), index = 0)

    touch { swipe(center + Offset(20f, 150f), center - Offset(20f, 150f), durationMillis = 300) }
    assertEquals("b1" to 0, where)

    zoomInAndPanPastTheEdge()

    assertEquals("b1" to 0, where)
    assertEquals(books, itemShown)
  }

  private fun ComposeUiTest.zoomInAndPanPastTheEdge() {
    touch {
      val c = center
      pinch(c - Offset(20f, 0f), c - Offset(200f, 0f), c + Offset(20f, 0f), c + Offset(200f, 0f))
    }
    val zoomed = shownPage("Page 1 of 2")
    touch { swipe(center, center - Offset(150f, 0f), durationMillis = 300) }
    assertTrue(shownPage("Page 1 of 2").left < zoomed.left - 100f, "panned left")
    repeat(4) {
      touch { swipe(centerRight - Offset(20f, 0f), centerLeft + Offset(20f, 0f), durationMillis = 200) }
    }
  }

  @Test
  fun closeAndBackLeaveTheBookOnItsList() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    val books = showBooksInTheQueue()
    val single = FixtureResults(listOf(ResultBook(THREE[0])))
    val closes = listOf<() -> Unit>(
      { onNodeWithContentDescription("Close").performTouchInput { click() } },
      { onRoot().performKeyInput { pressKey(Key.Escape) } },
    )
    for (close in closes) {
      openOverTheQueue(single, index = 0)
      close()
      mainClock.advanceTimeBy(2_000, ignoreFrameDuration = true)
      waitForIdle()
      assertNull(reader.session.value)
      assertEquals(books, itemShown)
    }
  }

  private fun ComposeUiTest.showAKeptPostInTheQueue(catAfter: Boolean = true): TabId {
    val browse = tabs.activeTab
    tabs.open(Route.Post("p1", md5 = null, originTags = emptyList()), background = true)
    val post = tabs.tabs.value.last()
    if (catAfter) tabs.open(Route.Grid(listOf("cat")), background = true)
    tabs.activate(post.id)
    if (!catAfter) tabs.close(browse.id)
    showTheQueue {}
    return post.id
  }

  private fun ComposeUiTest.openFromThePost() {
    runOnIdle { reader.open("b1", "Book one") }
    waitForPages("b1")
  }

  @Test
  fun aBookOpenedFromAKeptPostLeadsBackToItBothWaysAndTheNextSwipeGoesOnFromThePost() = runDesktopComposeUiTest(
    width = WIDTH,
    height = HEIGHT,
  ) {
    val post = showAKeptPostInTheQueue()
    openFromThePost()
    key(Key.PageDown)

    touch { swipeLeft() }
    assertNull(reader.session.value)
    assertEquals(post, tabs.activeTab.id)
    assertEquals(listOf("b1"), placesSent)
    assertTrue(fixture.get<SeenStore>().isSeen(bookSeenId("b1")))
    touch { swipeLeft() }
    assertEquals("Cat", itemShown)

    runOnIdle { tabs.activate(post) }
    openFromThePost()
    touch { swipeRight() }
    assertNull(reader.session.value)
    assertEquals(post, tabs.activeTab.id)
    touch { swipeRight() }
    assertEquals("Browse", itemShown)
  }

  @Test
  fun aBookOpenedFromTheOnlyQueueItemLeadsBackToItBothWays() = runDesktopComposeUiTest(
    width = WIDTH,
    height = HEIGHT,
  ) {
    val post = showAKeptPostInTheQueue(catAfter = false)
    for (swipe in listOf<TouchInjectionScope.() -> Unit>({ swipeRight() }, { swipeLeft() })) {
      openFromThePost()
      touch(swipe)
      assertNull(reader.session.value)
      assertNull(upNext.card)
      assertEquals(post, tabs.activeTab.id)
    }
  }

  @Test
  fun panningAZoomedBookOpenedFromAPostNeverMovesTheQueue() = runDesktopComposeUiTest(width = WIDTH, height = HEIGHT) {
    val post = showAKeptPostInTheQueue()
    openFromThePost()

    zoomInAndPanPastTheEdge()

    assertEquals("b1", reader.shown.value?.id)
    assertEquals(post, tabs.activeTab.id)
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
