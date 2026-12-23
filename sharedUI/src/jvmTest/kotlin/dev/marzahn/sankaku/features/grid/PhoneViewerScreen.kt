package dev.marzahn.sankaku.features.grid

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.Transition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.unit.toSize
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.features.auth.SignInController
import dev.marzahn.sankaku.features.post.FakeVideoPlayers
import dev.marzahn.sankaku.features.post.LocalVideoPlayback
import dev.marzahn.sankaku.features.post.voteState
import dev.marzahn.sankaku.tabs.COUNT_PILL
import dev.marzahn.sankaku.tabs.ClosedTabUndo
import dev.marzahn.sankaku.tabs.LocalOpenTabList
import dev.marzahn.sankaku.tabs.QueueSwipeHost
import dev.marzahn.sankaku.tabs.TabId
import dev.marzahn.sankaku.tabs.TabsController
import dev.marzahn.sankaku.tabs.noUpNext
import dev.marzahn.sankaku.ui.components.BottomRowLayout
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import dev.marzahn.sankaku.ui.theme.WithMotionSpeed
import kotlin.math.abs
import kotlin.time.Duration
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
  private var loadedCount = 0
  private var nextPointer = 0
  private var aParentTookOver = false
  var shown by mutableStateOf(false)
    private set
  var shownIndex by mutableIntStateOf(0)
    private set
  var queueOpened = 0
    private set
  var queue by mutableStateOf<TabsController?>(null)
    private set

  val signIn: SignInController get() = GlobalContext.get().get()

  val lastPostIndex: Int get() = loadedCount - 1

  fun showViewer(vararg posts: PostDto = arrayOf(ViewerPosts.picture)) = showViewer(queue = null, *posts)

  fun showViewer(queue: TabsController?, vararg posts: PostDto) {
    signIn.close()
    aParentTookOver = false
    queueOpened = 0
    shownIndex = 0
    shown = false
    opening = null
    motionSpeed = 1f
    this.queue = queue
    this.posts = posts.toList()
    loadedCount = posts.size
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
    shown = true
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
      AnimatedVisibility(shown, enter = EnterTransition.None, exit = ExitTransition.None) {
        opening = transition
        PhoneViewer(
          index = shownIndex,
          postAt = { posts.getOrNull(it) },
          loadedCount = posts.size,
          hasMore = false,
          sharedId = null,
          visibilityScope = this,
          onShow = { shownIndex = it },
          onClose = { shown = false },
          opening = ViewerOpening.Overlay(openings),
          queueFrom = queueFrom,
          barGrace = if (motionSpeed > 1f) Duration.ZERO else BAR_MOVE_GRACE,
        )
      }
    }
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
    check(!shown && opening?.isRunning == true) { "the viewer isn't closing" }
    openings++
    shown = true
  }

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

    private fun send(type: PointerEventType, pressed: Boolean) {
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
          timeMillis = test.mainClock.currentTime,
        )
      }
    }

    fun moveBy(by: Offset): ScreenFrame {
      at += by
      send(PointerEventType.Move, pressed = true)
      return hold()
    }

    fun moveTo(to: Offset): ScreenFrame = moveBy(to - at)

    fun hold(): ScreenFrame {
      test.mainClock.advanceTimeByFrame()
      return frame(at)
    }

    fun lift() {
      send(PointerEventType.Release, pressed = false)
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
    const val FRAMES_TO_TAKE_EFFECT = 3
    const val DOCKED_DRIFT = 0.1f
    const val FRAME_MS = 16L
    const val SETUP_MOTION_SPEED = 50f
  }
}
