package dev.marzahn.sankaku.features.grid

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Transition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.data.GridSettings
import dev.marzahn.sankaku.data.PostSizes
import dev.marzahn.sankaku.features.auth.SignInController
import dev.marzahn.sankaku.features.post.FakeVideoPlayers
import dev.marzahn.sankaku.features.post.LocalVideoPlayback
import dev.marzahn.sankaku.features.post.PostPicture
import dev.marzahn.sankaku.features.post.voteState
import dev.marzahn.sankaku.tabs.COUNT_PILL
import dev.marzahn.sankaku.tabs.ClosedTabUndo
import dev.marzahn.sankaku.tabs.LocalOpenTabList
import dev.marzahn.sankaku.tabs.QueueSwipeHost
import dev.marzahn.sankaku.tabs.TabId
import dev.marzahn.sankaku.tabs.TabsController
import dev.marzahn.sankaku.tabs.UNDO_CLOSE_LABEL
import dev.marzahn.sankaku.tabs.noUpNext
import dev.marzahn.sankaku.testing.TimedMove
import dev.marzahn.sankaku.ui.components.BottomRowLayout
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import dev.marzahn.sankaku.ui.theme.WithMotionSpeed
import kotlin.math.abs
import kotlin.time.Duration
import kotlinx.coroutines.flow.MutableStateFlow
import org.koin.core.context.GlobalContext

internal object ViewerPosts {
  val picture = PostDto(
    id = "p1",
    md5 = "aa11",
    rating = "s",
    status = "active",
    fileType = "image/png",
    fileWidth = 300,
    fileHeight = 400,
  )
  val nextPicture = picture.copy(id = "p2", md5 = "cc33")
  val unzoomablePicture = picture.copy(id = "g1", md5 = "dd44", fileType = "image/gif")
  val gridful = List(40) { unzoomablePicture.copy(id = "g${it + 1}", md5 = "dd${it + 1}") }
  val landscapeVideo = PostDto(
    id = "v1", md5 = "bb22", rating = "s", status = "active", fileType = "video/mp4", fileWidth = 400, fileHeight = 300,
    sampleUrl = "https://v.sankakucomplex.com/data/v1.mp4",
  )
}

internal enum class PhoneWindow(val width: Int, val height: Int) {
  Portrait(412, 915),
  Landscape(915, 412),
}

@OptIn(ExperimentalTestApi::class)
internal fun <T> phoneViewerTest(window: PhoneWindow = PhoneWindow.Portrait, block: PhoneViewerScreen.() -> T): T {
  val fixture = GridScreenFixture()
  fixture.start()
  try {
    return phoneViewerWindow(window, block)
  } finally {
    fixture.stop()
  }
}

@OptIn(ExperimentalTestApi::class)
internal fun <T> phoneViewerWindow(window: PhoneWindow = PhoneWindow.Portrait, block: PhoneViewerScreen.() -> T): T {
  val results = mutableListOf<T>()
  runDesktopComposeUiTest(window.width, window.height) { results += PhoneViewerScreen(this, window).block() }
  return results.single()
}

internal class ScreenFrame(
  val finger: Offset,
  val handleTop: Float,
  val pillY: Float,
  val lift: Float,
  val stop: SheetStop,
)

@OptIn(ExperimentalTestApi::class, InternalComposeUiApi::class)
internal class PhoneViewerScreen(
  private val test: ComposeUiTest,
  private val window: PhoneWindow = PhoneWindow.Portrait,
) {
  private val skiko = test as SkikoComposeUiTest
  private val players = FakeVideoPlayers()
  private val handleMatcher =
    hasContentDescription("Details") and SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription)
  private val voteControl =
    SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, voteState(userVote = null))
  private var opening: Transition<EnterExitState>? = null
  private var mounted = false
  private var run by mutableIntStateOf(0)
  private var openings by mutableIntStateOf(0)
  private var motionSpeed by mutableFloatStateOf(1f)
  private var posts by mutableStateOf<List<PostDto>>(emptyList())
  private var grid by mutableStateOf<LazyStaggeredGridState?>(null)
  private var chromeHeight by mutableStateOf(0.dp)
  private var pictureElsewhere by mutableStateOf<Dp?>(null)
  private var transitionActive = false
  private var cells = emptyList<Rect>()
  private var loadedCount = 0
  private var nextPointer = 0
  private var aParentTookOver = false
  var shown by mutableStateOf(false)
    private set
  var shownIndex by mutableIntStateOf(0)
    private set
  private var sharedId by mutableStateOf<String?>(null)
  private var viewerOnScreen by mutableStateOf(viewerOverTheGrid())
  var queueOpened = 0
    private set
  var queue by mutableStateOf<TabsController?>(null)
    private set

  private var mode by mutableStateOf(ViewerMode.Overlay)

  val signIn: SignInController get() = GlobalContext.get().get()

  private val undo: ClosedTabUndo get() = GlobalContext.get().get()

  private val barQueue: TabsController get() = GlobalContext.get().get()

  val lastPostIndex: Int get() = loadedCount - 1

  fun showViewer(vararg posts: PostDto = arrayOf(ViewerPosts.picture)) = showViewer(queue = null, *posts)

  fun showViewer(queue: TabsController?, vararg posts: PostDto) {
    show(posts.toList(), queue)
    shown = true
  }

  fun showLonePost(queue: TabsController, post: PostDto) {
    show(listOf(post), queue, mode = ViewerMode.Tab)
    shown = true
  }

  fun offerUndoOfADrop() {
    val dropped = Route.Post("dropped", md5 = null, originTags = emptyList())
    barQueue.open(dropped, background = true)
    undo.close(barQueue.tabs.value.first { it.top == dropped }.id)
  }

  fun undoArrow(): Rect = skiko.runWithoutImplicitWait {
    test.onNodeWithContentDescription(UNDO_CLOSE_LABEL).fetchSemanticsNode().boundsInRoot
  }

  fun dropUndone(): Boolean = undo.pending.value == null && barQueue.closed.value.isEmpty()

  fun openFromGrid(cell: Int, chromeAbove: Dp = 0.dp) {
    chromeHeight = chromeAbove
    GlobalContext.get().get<GridSettings>().setCellWidth(PostSizes.Desktop.min)
    show(ViewerPosts.gridful, grid = LazyStaggeredGridState())
    framesUntil(MAX_GRID_FRAMES) { shownCells().isNotEmpty() }
    cells = shownCells()
    tap(onCell(cell))
    check(shown) { "the tap on cell $cell didn't open its post" }
  }

  private fun show(
    posts: List<PostDto>,
    queue: TabsController? = null,
    grid: LazyStaggeredGridState? = null,
    mode: ViewerMode = ViewerMode.Overlay,
  ) {
    signIn.close()
    undo.pending.value?.let(undo::end)
    barQueue.forgetClosed()
    this.mode = mode
    aParentTookOver = false
    queueOpened = 0
    shownIndex = 0
    shown = false
    opening = null
    motionSpeed = 1f
    viewerOnScreen = viewerOverTheGrid()
    pictureElsewhere = null
    this.queue = queue
    this.grid = grid
    replacePosts(posts)
    sharedId = posts.firstOrNull()?.id
    if (!mounted) {
      mounted = true
      test.setContent {
        SankakuTheme {
          WithMotionSpeed(this@PhoneViewerScreen.motionSpeed) {
            Box(Modifier.fillMaxSize().pointerInput(Unit) { giveTheGestureToAParentWhenItTakesOver() }) {
              CompositionLocalProvider(
                LocalVideoPlayback provides players.playback,
                LocalOpenTabList provides { queueOpened++ },
              ) {
                key(run) {
                  InQueue(this@PhoneViewerScreen.queue) { from -> Viewer(this@PhoneViewerScreen.posts, from) }
                }
              }
            }
          }
        }
      }
      test.waitForIdle()
      test.mainClock.autoAdvance = false
    } else {
      run++
      test.mainClock.advanceTimeByFrame()
    }
  }

  private fun viewerOverTheGrid() = ViewerOnScreen(overTouchGrid = true) { shown }

  fun replacePosts(posts: List<PostDto>) {
    this.posts = posts
    loadedCount = posts.size
  }

  private fun shownCells(): List<Rect> = skiko.runWithoutImplicitWait {
    posts.indices.mapNotNull { index ->
      test.onAllNodesWithTag(gridCellTag(index)).fetchSemanticsNodes().singleOrNull()?.boundsInRoot
    }
  }

  fun onCell(index: Int): Offset = cells[index].let { Offset(it.center.x, it.top + it.height / 4) }

  fun isOnCell(index: Int, at: Offset): Boolean = at in cells[index]

  private fun pagerNode(): SemanticsNode = skiko.runWithoutImplicitWait {
    test.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.PageRight)).fetchSemanticsNode()
  }

  fun card(): Rect = pagerNode().let { Rect(it.positionInRoot, it.size.toSize()) }

  private fun pagerScroll(): Float = pagerNode().config[SemanticsProperties.HorizontalScrollAxisRange].value()

  fun untilAFlingMovesThePager() {
    val pageWidth = card().width
    var last = pagerScroll()
    repeat(MAX_FRAMES_TO_FLING) {
      frames(1)
      val scroll = pagerScroll()
      if (scroll != last && scroll % pageWidth != 0f) return
      last = scroll
    }
    error("no fling moved the pager between two pages")
  }

  fun firstVisibleCell(): Int = checkNotNull(grid) { "the viewer isn't over a grid" }.firstVisibleItemIndex

  fun gridScrolled(): Boolean = grid?.canScrollBackward == true

  fun gridTop(): Float = viewerOnScreen.grid.top

  fun cellTop(index: Int): Float = skiko.runWithoutImplicitWait {
    test.onNodeWithTag(gridCellTag(index)).fetchSemanticsNode().positionInRoot.y
  }

  fun movePictureElsewhere() {
    pictureElsewhere = 40.dp
    frames(FRAMES_TO_TAKE_EFFECT)
    pictureElsewhere = 80.dp
    framesUntil(MAX_SETTLE_FRAMES) { transitionActive }
    check(transitionActive) { "no picture moves" }
  }

  fun cards(): Int = viewerOnScreen.cards.size

  fun lowestCard(): ViewerCard = viewerOnScreen.cards.first()

  fun landingCards(): Int = skiko.runWithoutImplicitWait {
    test.onAllNodesWithTag(LANDING_CARD).fetchSemanticsNodes().size
  }

  fun openPost(index: Int) {
    viewerOnScreen.open(posts[index].id, closing = ShownPost(sharedId, shownIndex, openings))
    openings++
    step(index)
    shown = true
  }

  private fun step(index: Int) {
    shownIndex = index
    sharedId = posts[index].id
  }

  fun <T> withSetupMotion(speed: Float = SETUP_MOTION_SPEED, block: () -> T): T {
    motionSpeed = speed
    return try {
      block()
    } finally {
      motionSpeed = 1f
    }
  }

  @Composable
  private fun InQueue(queue: TabsController?, content: @Composable (TabId?) -> Unit) {
    if (queue == null) return content(null)
    val activeId by queue.active.collectAsState()
    val tabList by queue.tabs.collectAsState()
    val active = tabList.first { it.id == activeId }
    QueueSwipeHost(
      active,
      tabs = queue,
      upNext = noUpNext(queue),
      undo = ClosedTabUndo(queue),
      preload = { _, _ -> emptyMap() },
      content = {
        content(active.id)
      },
    )
  }

  @Composable
  private fun Viewer(posts: List<PostDto>, queueFrom: TabId?) {
    SharedTransitionLayout {
      val grid = grid
      if (grid != null) Grid(posts, grid)
      pictureElsewhere?.let { PictureElsewhere(it) }
      val active = isTransitionActive
      SideEffect { transitionActive = active }
      val viewer = CardContent(
        ShownPost(sharedId, shownIndex, openings),
        onShow = ::step,
        onClose = { shown = false },
      )
      ViewerVisibility(viewerOnScreen) { card ->
        if (card === viewerOnScreen.current) opening = transition
        val content = card.content(viewer, posts.size) { posts[it].id } ?: return@ViewerVisibility
        PhoneViewer(
          index = content.post.index,
          pictureAt = { posts.getOrNull(it)?.let(PostPicture::Loaded) },
          loadedCount = posts.size,
          hasMore = false,
          sharedId = if (grid == null) null else content.post.id,
          visibilityScope = this,
          card = card,
          onShow = content.onShow,
          onClose = content.onClose,
          opening = ViewerOpening.Overlay(content.post.opening),
          mode = mode,
          queueFrom = queueFrom,
          barGrace = if (motionSpeed > 1f) Duration.ZERO else BAR_MOVE_GRACE,
        )
      }
    }
  }

  @Composable
  private fun SharedTransitionScope.PictureElsewhere(size: Dp) {
    AnimatedContent(size) { shownSize ->
      Box(
        Modifier.size(shownSize).sharedBounds(rememberSharedContentState("picture elsewhere"), this@AnimatedContent),
      )
    }
  }

  @Composable
  private fun SharedTransitionScope.Grid(posts: List<PostDto>, state: LazyStaggeredGridState) {
    val pages = remember(posts) { MutableStateFlow(PagingData.from(posts)) }
    PostGrid(
      items = pages.collectAsLazyPagingItems(),
      overrides = emptyMap(),
      state = state,
      viewer = viewerOnScreen,
      sharedId = sharedId,
      cursor = null,
      onOpen = ::openPost,
      onOpenInNewTab = {},
      onToggleFavourite = { _, _ -> false },
      modifier = Modifier.padding(top = chromeHeight),
    )
  }

  private suspend fun PointerInputScope.giveTheGestureToAParentWhenItTakesOver() = awaitPointerEventScope {
    while (true) {
      val event = awaitPointerEvent(PointerEventPass.Initial)
      if (aParentTookOver) event.changes.forEach { it.consume() }
    }
  }

  fun startClosing() {
    shown = false
  }

  fun reopen() {
    shown = true
  }

  fun openAgainMidClose() {
    check(stillClosing()) { "the viewer isn't closing" }
    openPost(shownIndex)
  }

  fun stillClosing(): Boolean = !shown && opening?.isRunning == true

  fun stillOpening(): Boolean = opening?.let { it.currentState != it.targetState } == true

  fun frames(count: Int) = test.mainClock.advanceTimeBy(count * FRAME_MS)

  fun framesUntil(maxFrames: Int, condition: () -> Boolean) {
    repeat(maxFrames) {
      frames(1)
      if (condition()) return
    }
  }

  fun openUntilDocked() {
    test.mainClock.advanceTimeByFrame()
    var prev = barAndHandle().let { (pillY, handleTop) -> pillY - handleTop }
    repeat(MAX_OPENING_FRAMES) {
      test.mainClock.advanceTimeByFrame()
      val (pillY, handleTop) = barAndHandle()
      val offset = pillY - handleTop
      if (!barAtTheGridsPlace(pillY) && abs(offset - prev) < DOCKED_DRIFT) return
      prev = offset
    }
    error("the bar never docked")
  }

  fun barDockedOverAFrame(): Boolean {
    val offset = barAndHandle().let { (pillY, handleTop) -> pillY - handleTop }
    test.mainClock.advanceTimeByFrame()
    val (pillY, handleTop) = barAndHandle()
    return !barAtTheGridsPlace(pillY) && abs((pillY - handleTop) - offset) < DOCKED_DRIFT
  }

  private fun barAndHandle(): Pair<Float, Float> = skiko.runWithoutImplicitWait {
    val root = test.onRoot(useUnmergedTree = true).fetchSemanticsNode()
    var handleTop: Float? = null
    var pillY: Float? = null
    fun visit(node: SemanticsNode) {
      val config = node.config
      if (pillY == null && config.getOrNull(SemanticsProperties.TestTag) == COUNT_PILL) {
        pillY = node.positionInRoot.y + node.size.height / 2f
      }
      if (handleTop == null && handleMatcher.matches(node)) {
        handleTop = node.boundsInRoot.top
      }
      if (handleTop != null && pillY != null) return
      for (child in node.children) visit(child)
    }
    visit(root)
    checkNotNull(pillY) { "bar not found" } to checkNotNull(handleTop) { "handle not found" }
  }

  fun waitOutTheBarGrace() {
    if (motionSpeed == 1f) {
      test.mainClock.advanceTimeBy(BAR_MOVE_GRACE.inWholeMilliseconds, ignoreFrameDuration = true)
    }
    frames(FRAMES_TO_TAKE_EFFECT)
  }

  fun settleTheOpen() {
    openUntilDocked()
    framesUntil(MAX_OPENING_FRAMES) { !stillOpening() }
    check(!stillOpening()) { "the open never settled" }
    waitOutTheBarGrace()
  }

  fun openToPeek() {
    frames(1)
    settleTheOpen()
  }

  fun openToHalf() {
    openToPeek()
    tap(handle().center)
    untilTheSheetRests()
  }

  fun untilTheSheetReaches(stop: SheetStop) {
    repeat(MAX_SETTLE_FRAMES) {
      test.mainClock.advanceTimeByFrame()
      if (abs(sheetLift() - shownStops().at(stop)) < 1f) return
    }
    error("the sheet never reached $stop")
  }

  fun untilTheSheetRests() {
    var last = Float.NaN
    var stillFrames = 0
    repeat(MAX_SETTLE_FRAMES) {
      test.mainClock.advanceTimeByFrame()
      val lift = sheetLift()
      stillFrames = if (lift == last) stillFrames + 1 else 0
      if (stillFrames == REST_FRAMES) return
      last = lift
    }
    error("the sheet never came to rest")
  }

  fun centreX(): Float = window.width / 2f

  fun gridBarPlace(): Offset =
    Offset(window.width / 2f, window.height - BottomRowLayout.CentreLine.value * test.density.density)

  fun voteRow(x: Float) = Offset(x, gridBarPlace().y)

  fun bar(): Rect = skiko.runWithoutImplicitWait {
    val pill = test.onNodeWithTag(COUNT_PILL).fetchSemanticsNode()
    Rect(pill.positionInRoot, pill.size.toSize())
  }

  fun barDrawn(): Boolean = skiko.runWithoutImplicitWait {
    !test.onNodeWithTag(COUNT_PILL).fetchSemanticsNode().boundsInRoot.isEmpty
  }

  fun pillCentreY(): Float = bar().center.y

  fun barAtTheGridsPlace(): Boolean = barAtTheGridsPlace(pillCentreY())

  private fun barAtTheGridsPlace(pillY: Float): Boolean = abs(pillY - gridBarPlace().y) < 1f

  private fun handleNode() = skiko.runWithoutImplicitWait {
    test.onNode(handleMatcher).fetchSemanticsNode()
  }

  fun handle(): Rect = handleNode().boundsInRoot

  fun handleTop(): Float = handle().top

  fun sheetStop(): SheetStop {
    val spoken = handleNode().config.getOrNull(SemanticsProperties.StateDescription)
    return SheetStop.entries.first { it.spoken == spoken }
  }

  private fun sheetRange(): ScrollAxisRange = skiko.runWithoutImplicitWait {
    val root = test.onRoot(useUnmergedTree = true).fetchSemanticsNode()
    var found: ScrollAxisRange? = null
    fun visit(node: SemanticsNode) {
      if (found != null) return
      node.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.let { range ->
        if (node.hasDescendant(handleMatcher)) {
          found = range
          return
        }
      }
      for (child in node.children) visit(child)
    }
    visit(root)
    checkNotNull(found) { "sheet range not found" }
  }

  fun sheetLift(): Float = sheetRange().value()

  fun shownStops(): SheetStops =
    sheetStops(peekTop = sheetRange().maxValue(), height = window.height.toFloat())

  fun sheetStopLifts(): List<Float> = shownStops().all

  fun votes(): Rect = skiko.runWithoutImplicitWait {
    test.onNode(voteControl).fetchSemanticsNode().boundsInRoot
  }

  fun pictureAboveTheSheet(): Offset = Offset(centreX(), handleTop() / 2)

  private fun shownEndPage() = skiko.runWithoutImplicitWait {
    test.onAllNodesWithTag(ViewerEndTag).fetchSemanticsNodes().singleOrNull { abs(it.positionInRoot.x) < 1f }
  }

  fun endPageShown(): Boolean = shownEndPage() != null

  fun endPage(): Rect = checkNotNull(shownEndPage()) { "the end page isn't shown" }.boundsInRoot

  fun pictureClearOfItsRetryButton(): Offset = Offset(centreX() / 2, handleTop() / 2)

  fun positionPillTop(): Float = skiko.runWithoutImplicitWait {
    test.onNodeWithContentDescription(positionDescription(shownIndex, loadedCount, hasMore = false))
      .fetchSemanticsNode().boundsInRoot.top
  }

  fun touchSlop(): Float {
    var slop = 0f
    test.onRoot().performTouchInput { slop = viewConfiguration.touchSlop }
    return slop
  }

  fun tap(at: Offset) {
    test.onRoot().performTouchInput { click(at) }
  }

  fun dragDownOnThePicture() {
    val finger = press(pictureAboveTheSheet())
    repeat(CLOSING_DRAG_MOVES) { finger.moveBy(Offset(0f, CLOSING_DRAG_STEP)) }
    finger.lift()
  }

  fun closeWithADragDown(framesIn: Int = FRAMES_INTO_THE_CLOSE) {
    dragDownOnThePicture()
    framesUntil(MAX_SETTLE_FRAMES) { !shown }
    frames(framesIn)
    check(stillClosing()) { "the viewer isn't closing" }
  }

  fun press(at: Offset): Finger = Finger(nextPointer++, at)

  private fun SemanticsNode.hasDescendant(matcher: SemanticsMatcher): Boolean =
    children.any { matcher.matches(it) || it.hasDescendant(matcher) }

  private fun frame(finger: Offset): ScreenFrame = skiko.runWithoutImplicitWait {
    val root = test.onRoot(useUnmergedTree = true).fetchSemanticsNode()
    var handleNode: SemanticsNode? = null
    var pillNode: SemanticsNode? = null
    var sheetRange: ScrollAxisRange? = null
    fun visit(node: SemanticsNode) {
      val config = node.config
      if (pillNode == null && config.getOrNull(SemanticsProperties.TestTag) == COUNT_PILL) pillNode = node
      if (handleNode == null && handleMatcher.matches(node)) handleNode = node
      if (sheetRange == null) config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.let { range ->
        if (node.hasDescendant(handleMatcher)) sheetRange = range
      }
      if (handleNode != null && pillNode != null && sheetRange != null) return
      for (child in node.children) visit(child)
    }
    visit(root)
    val handle = checkNotNull(handleNode) { "handle not found" }
    val pill = checkNotNull(pillNode) { "bar not found" }
    val lift = checkNotNull(sheetRange) { "sheet range not found" }.value()
    val pillY = pill.positionInRoot.y + pill.size.height / 2f
    val spoken = handle.config.getOrNull(SemanticsProperties.StateDescription)
    val stop = SheetStop.entries.first { it.spoken == spoken }
    ScreenFrame(finger, handle.boundsInRoot.top, pillY, lift, stop)
  }

  inner class Finger internal constructor(private val pointer: Int, start: Offset) {
    var at = start
      private set

    init {
      send(PointerEventType.Press, pressed = true)
    }

    private fun send(type: PointerEventType, pressed: Boolean, afterMillis: Long = 0) {
      skiko.runOnUiThread {
        skiko.scene.sendPointerEvent(
          eventType = type,
          pointers = listOf(
            ComposeScenePointer(
              id = PointerId(pointer.toLong()),
              position = at,
              pressed = pressed,
              type = PointerType.Touch,
            ),
          ),
          timeMillis = test.mainClock.currentTime + afterMillis,
        )
      }
    }

    fun scrollBy(by: Offset) {
      at += by
      send(PointerEventType.Move, pressed = true)
      test.mainClock.advanceTimeByFrame()
    }

    fun moveBy(by: Offset): ScreenFrame {
      scrollBy(by)
      return frame(at)
    }

    fun moveTo(to: Offset): ScreenFrame = moveBy(to - at)

    fun hold(): ScreenFrame {
      test.mainClock.advanceTimeByFrame()
      return frame(at)
    }

    fun moveWithinAFrame(moves: List<TimedMove>) = moves.forEach { move ->
      at = at.copy(x = move.x)
      send(PointerEventType.Move, pressed = true, move.atMillis)
    }

    fun lift(afterMillis: Long = 0) {
      send(PointerEventType.Release, pressed = false, afterMillis)
    }

    fun cancel() {
      aParentTookOver = true
      lift()
      test.mainClock.advanceTimeByFrame()
      aParentTookOver = false
    }
  }

  private companion object {
    const val MAX_OPENING_FRAMES = 120
    const val MAX_SETTLE_FRAMES = 120
    const val REST_FRAMES = 4
    const val MAX_FRAMES_TO_FLING = 10
    const val FRAMES_TO_TAKE_EFFECT = 3
    const val DOCKED_DRIFT = 0.1f
    const val FRAME_MS = 16L
    const val MAX_GRID_FRAMES = 60
    const val FRAMES_INTO_THE_CLOSE = 12
    const val CLOSING_DRAG_MOVES = 20
    const val CLOSING_DRAG_STEP = 16f
    const val SETUP_MOTION_SPEED = 50f
  }
}
