package dev.marzahn.sankaku.tabs

import androidx.compose.animation.core.AnimationConstants
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.overscroll
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.marzahn.sankaku.PlatformPredictiveBackHandler
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.features.grid.BarInsets
import dev.marzahn.sankaku.features.grid.LocalBarInsets
import dev.marzahn.sankaku.features.grid.LonePostPeek
import dev.marzahn.sankaku.features.grid.rememberBarInsets
import dev.marzahn.sankaku.features.grid.PostOrigin
import dev.marzahn.sankaku.features.grid.Rating
import dev.marzahn.sankaku.features.post.postOriginLabel
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.shell.LocalChromePadding
import dev.marzahn.sankaku.ui.components.BlockEndLine
import dev.marzahn.sankaku.ui.components.PlaceText
import dev.marzahn.sankaku.ui.components.spatialSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import kotlin.math.abs
import kotlin.math.sign

internal enum class SwipeStart {
  Wait,

  Take,

  LetGo,
}

internal fun swipeStart(dx: Float, dy: Float, slop: Float): SwipeStart = when {
  abs(dy) >= slop -> SwipeStart.LetGo
  abs(dx) >= 2 * slop -> SwipeStart.Take
  else -> SwipeStart.Wait
}

internal enum class QueueMove { Previous, Next, Stay, Close, Return, Back }

internal fun swipeTarget(
  offset: Float,
  velocity: Float,
  width: Float,
  minFling: Float,
  hasPrevious: Boolean,
  hasNext: Boolean,
): QueueMove {
  val towards = when {
    abs(velocity) >= minFling -> sign(velocity)
    abs(offset) >= width / 2 -> sign(offset)
    else -> 0f
  }
  return when {
    towards > 0f && offset > 0f && hasPrevious -> QueueMove.Previous
    towards < 0f && offset < 0f && hasNext -> QueueMove.Next
    else -> QueueMove.Stay
  }
}

data class SwipeWays(val back: Boolean, val forward: Boolean) {
  internal fun within(towardsEnd: Float): Float =
    towardsEnd.coerceIn(if (forward) Float.NEGATIVE_INFINITY else 0f, if (back) Float.POSITIVE_INFINITY else 0f)

  internal infix fun and(other: SwipeWays) = SwipeWays(back && other.back, forward && other.forward)

  companion object {
    internal val None = SwipeWays(back = false, forward = false)
    val Both = SwipeWays(back = true, forward = true)
    val OnlyOn = SwipeWays(back = false, forward = true)
  }
}

internal data class QueueExit(val from: TabId, val ways: SwipeWays = SwipeWays.Both)

internal fun swipeWays(behind: Behind?, ahead: Ahead): SwipeWays =
  SwipeWays(back = behind != null, forward = ahead != Ahead.Nothing)

internal enum class QueueBack { Previous, Close, Return, RunStart, Tab, Deck }

internal fun queueBack(
  cardUp: Boolean,
  lonePost: Boolean,
  previous: Boolean,
  opened: Boolean = false,
  sorting: Boolean = false,
  deckWaiting: Boolean = false,
  jumped: Boolean = false,
  keptRun: Boolean = false,
): QueueBack = when {
  cardUp -> QueueBack.Previous
  sorting -> QueueBack.Deck
  keptRun -> QueueBack.RunStart
  jumped -> QueueBack.Return
  opened -> QueueBack.Close
  lonePost && previous -> QueueBack.Previous
  deckWaiting -> QueueBack.Deck
  else -> QueueBack.Tab
}

internal val MIN_FLING = 400.dp

@Stable
class QueueSwipeState internal constructor(
  private val scope: CoroutineScope,
  private val spec: AnimationSpec<Float>,
  private val move: (QueueMove) -> Boolean,
) {
  var offset by mutableFloatStateOf(0f)
    private set

  internal var width by mutableIntStateOf(0)
  internal var ways by mutableStateOf(SwipeWays.None)

  internal var overscroll: OverscrollEffect? = null

  internal var direction = 1f

  internal var leaving by mutableStateOf<TabId?>(null)
    private set

  private var job: Job? = null

  private var pendingCommit: QueueMove? = null

  internal var closing by mutableStateOf(false)
    private set

  val active: Boolean get() = offset != 0f || job?.isActive == true

  private val reach: ClosedFloatingPointRange<Float>
    get() = (if (ways.forward) -width.toFloat() else 0f)..(if (ways.back || closing) width.toFloat() else 0f)

  internal val isSettlingCommit: Boolean get() = pendingCommit != null || leaving != null

  internal fun offsetFor(id: TabId): Float = if (leaving != null && leaving != id) 0f else offset

  internal var waysThroughFinds by mutableStateOf(SwipeWays.None)

  internal var isUnderAPillThatStays: () -> Boolean by mutableStateOf({ false })

  internal var isBackGesture = false
    private set

  internal fun start(closingMove: QueueMove? = null) {
    isBackGesture = closingMove != null
    job?.cancel()
    val pending = pendingCommit
    pendingCommit = null
    if (pending != null) {
      val _ = move(pending)
      landed()
    } else if (leaving != null) {
      landed()
    }
    closing = closingMove?.bringsItsOwnItem == true
  }

  internal fun dragBy(towardsEnd: Float) {
    val effect = overscroll
    if (effect == null) {
      offset = (offset + towardsEnd).coerceIn(reach)
      return
    }
    effect.applyToScroll(Offset(towardsEnd * direction, 0f), NestedScrollSource.UserInput) { available ->
      val before = offset
      offset = (before + available.x * direction).coerceIn(reach)
      Offset((offset - before) * direction, 0f)
    }
  }

  internal fun release(velocity: Float, minFling: Float, from: TabId) {
    val target = swipeTarget(offset, velocity, width.toFloat(), minFling, ways.back, ways.forward)
    val atEnd = offset == 0f && ((velocity > 0f && !ways.back) || (velocity < 0f && !ways.forward))
    pendingCommit = target.takeIf { it != QueueMove.Stay }
    job = scope.launch {
      val effect = overscroll
      if (effect == null) {
        settle(target, from, velocity)
        return@launch
      }
      effect.applyToFling(Velocity(velocity * direction, 0f)) { available ->
        settle(target, from, available.x * direction)
        if (atEnd) Velocity.Zero else available
      }
    }
  }

  internal fun pullBack(progress: Float, move: QueueMove = QueueMove.Back) {
    start(move)
    offset = (progress * width * BACK_SHARE).coerceIn(reach)
  }

  internal fun springBack() {
    job = scope.launch {
      slide(0f, velocity = 0f)
      closing = false
    }
  }

  internal fun back(from: TabId, move: QueueMove = QueueMove.Back) {
    start(move)
    pendingCommit = move.takeIf { it != QueueMove.Stay }
    job = scope.launch { settle(move, from) }
  }

  private val QueueMove.bringsItsOwnItem get() = this == QueueMove.Close || this == QueueMove.Return

  private suspend fun settle(target: QueueMove, from: TabId, velocity: Float = 0f) {
    val to = when (target) {
      QueueMove.Previous, QueueMove.Back, QueueMove.Close, QueueMove.Return -> width.toFloat()
      QueueMove.Next -> -width.toFloat()
      QueueMove.Stay -> 0f
    }
    slide(to, velocity)
    if (target == QueueMove.Stay) return
    pendingCommit = null
    leaving = from
    if (!move(target)) landed()
  }

  private suspend fun slide(to: Float, velocity: Float) {
    val from = offset
    if (from == to) return
    val animation = TargetBasedAnimation(
      spec,
      Float.VectorConverter,
      from,
      to,
      Float.VectorConverter.convertToVector(velocity),
    )
    var start = AnimationConstants.UnspecifiedTime
    var done = false
    while (!done) {
      withFrameNanos { now ->
        if (start == AnimationConstants.UnspecifiedTime) start = now - FIRST_FRAME_NANOS
        val played = now - start
        val value = animation.getValueFromNanos(played)
        done = animation.isFinishedFromNanos(played) || (value - to) * (from - to) <= 0f || abs(value - to) < LAND_PX
        offset = if (done) to else value
      }
    }
  }

  internal fun landed() {
    leaving = null
    offset = 0f
    closing = false
  }

  internal fun abandon() {
    job?.cancel()
    pendingCommit = null
    landed()
  }
}

@Composable
internal fun rememberQueueSwipeState(
  tabs: TabsController,
  upNext: UpNextState,
  undo: ClosedTabUndo,
  onMoved: (QueueMove) -> Unit = {},
): QueueSwipeState {
  val closeUndo by rememberUpdatedState(undo)
  val moved by rememberUpdatedState(onMoved)
  val scope = rememberCoroutineScope()
  val spec = spatialSpec<Float>()
  return remember(tabs) {
    QueueSwipeState(scope, spec) { move ->
      when (move) {
        QueueMove.Previous -> upNext.back()
        QueueMove.Back -> if (upNext.card != null) upNext.back() else tabs.backToPrevious()
        QueueMove.Next -> upNext.forward()
        QueueMove.Stay -> false
        QueueMove.Close -> closeUndo.closeBack(tabs.activeTab.id)
        QueueMove.Return -> tabs.backReturn(tabs.activeTab.id)
      }.also { moved(move) }
    }
  }
}

private const val BACK_SHARE = 0.25f

private const val FIRST_FRAME_NANOS = 16_000_000L

private const val LAND_PX = 1f

val LocalQueueSwipe = staticCompositionLocalOf<QueueSwipeState?> { null }

val LocalQueueActions = compositionLocalOf<List<CustomAccessibilityAction>> { emptyList() }

data class PicturePeek(val words: PeekWords, val picture: LoadedNeighbour?)

@Stable
class QueuePictureSwipe internal constructor(
  private val state: QueueSwipeState,
  private val from: TabId,
  val previous: PicturePeek?,
  val next: PicturePeek?,
  private val drawnBy: MutableState<Int>,
) {
  val drawn: Boolean get() = drawnBy.value > 0

  fun drawing(): () -> Unit {
    drawnBy.value++
    return { drawnBy.value-- }
  }

  fun offset(): Float {
    val offset = state.offsetFor(from)
    return if (drawn && ((offset > 0f && previous != null) || (offset < 0f && next != null))) offset else 0f
  }

  val direction: Float get() = state.direction
}

val LocalQueuePictureSwipe = compositionLocalOf<QueuePictureSwipe?> { null }

val LocalQueueClosePeek = compositionLocalOf<ClosePeek?> { null }

@Stable
class ClosePeek internal constructor(
  private val next: String,
  val isSaidByThePill: Boolean,
  val behind: @Composable () -> Unit,
) {
  @Composable
  fun Line(modifier: Modifier = Modifier) {
    if (isSaidByThePill) return
    val line = PlaceText(next).comingNext()
    BlockEndLine(line, modifier.semantics { hideFromAccessibility() }.padding(horizontal = 16.dp))
  }
}

internal fun QueueSwipeState.goesThroughFinds(from: TabId): Boolean {
  val offset = offsetFor(from)
  val goesThrough = if (offset > 0f) waysThroughFinds.back else offset < 0f && waysThroughFinds.forward
  return goesThrough && !isBackGesture
}

@Composable
internal fun isSwipedThroughFinds(swipe: QueueSwipeState?, from: TabId?): Boolean {
  val isThrough by remember(swipe, from) {
    derivedStateOf { from != null && swipe?.goesThroughFinds(from) == true }
  }
  return isThrough
}

@Composable
internal fun Modifier.staysPutThroughFinds(from: TabId?): Modifier {
  val swipe = LocalQueueSwipe.current
  val pictureSwipe = LocalQueuePictureSwipe.current
  if (swipe == null || from == null) return this
  return graphicsLayer {
    val screenOffset = swipe.offsetFor(from) - (pictureSwipe?.offset() ?: 0f)
    translationX = if (swipe.goesThroughFinds(from)) -screenOffset * swipe.direction else 0f
  }
}

internal fun Modifier.hiddenUnderAPillThatStays(swipe: QueueSwipeState?): Modifier =
  if (swipe == null) this else graphicsLayer { alpha = if (swipe.isUnderAPillThatStays()) 0f else 1f }

internal class CoordinatesSlot {
  var coordinates: LayoutCoordinates? = null
}

@Composable
internal fun rememberCoordinatesSlot(): CoordinatesSlot {
  val slot = remember { CoordinatesSlot() }
  DisposableEffect(slot) { onDispose { slot.coordinates = null } }
  return slot
}

fun Modifier.queueSwipe(
  enabled: Boolean,
  from: TabId?,
  claimSideways: Boolean = false,
  ways: SwipeWays = SwipeWays.Both,
): Modifier = composed {
  val state = LocalQueueSwipe.current
  if ((state == null || from == null) && !claimSideways) return@composed this
  val isEnabled by rememberUpdatedState(enabled && state != null && from != null)
  val tab by rememberUpdatedState(from)
  val currentWays by rememberUpdatedState(ways)
  val insets by rememberUpdatedState(WindowInsets.systemGestures)
  val density = LocalDensity.current
  val direction = LocalLayoutDirection.current
  val placed = rememberCoordinatesSlot()
  onGloballyPositioned { placed.coordinates = it }.pointerInput(state, density, direction, claimSideways) {
    queueSwipeGesture(
      SwipeGestureConfig(
        env = SwipeEnvironment(placed, density, direction) { insets },
        canMove = { isEnabled },
        claimSideways = claimSideways,
        ways = { currentWays },
        state = { state },
        from = { tab },
      ),
    )
  }
}

private class SwipeEnvironment(
  val placed: CoordinatesSlot,
  val density: Density,
  val direction: LayoutDirection,
  val insets: () -> WindowInsets,
) {
  fun inEdge(downX: Float, windowWidth: Int): Boolean {
    val gestureInsets = insets()
    return downX < gestureInsets.getLeft(density, direction) ||
      downX >= windowWidth - gestureInsets.getRight(density, direction)
  }
}

private class SwipeGestureConfig(
  val env: SwipeEnvironment,
  val canMove: () -> Boolean,
  val claimSideways: Boolean,
  val ways: () -> SwipeWays,
  val state: () -> QueueSwipeState?,
  val from: () -> TabId?,
)

private class SwipeTouch(
  val down: PointerInputChange,
  val coordinates: LayoutCoordinates,
  val initiallyMovable: Boolean,
  val track: QueueSwipeTrack,
) {
  fun follow(change: PointerInputChange) = track.follow(change) { coordinates.localToWindow(it).x }
}

private fun activeSwipeChange(
  changes: List<PointerInputChange>,
  touch: SwipeTouch,
  claimed: Boolean,
): PointerInputChange? {
  if (!touch.coordinates.isAttached || changes.count { it.pressed } > 1) return null
  return changes.find { it.id == touch.down.id }?.takeIf { it.pressed && (!it.isConsumed || claimed) }
}

private class SwipeTakeState(var claimed: Boolean = false, var movable: Boolean)

private enum class TakeOutcome { Continue, Cancel, Taken }

private fun stepSwipeTake(
  change: PointerInputChange,
  touch: SwipeTouch,
  config: SwipeGestureConfig,
  slop: Float,
  state: SwipeTakeState,
): TakeOutcome {
  touch.follow(change)
  val dx = touch.track.dx
  val decision = swipeStart(dx, change.position.y - touch.down.position.y, slop)
  val taken = decision == SwipeStart.Take && state.movable
  val leadsSomewhere = touch.track.travelled != 0f
  val claims = config.claimSideways && leadsSomewhere && abs(dx) >= slop
  return when {
    decision == SwipeStart.LetGo && !state.claimed -> TakeOutcome.Cancel
    taken && !leadsSomewhere -> TakeOutcome.Cancel
    taken -> {
      change.consume()
      TakeOutcome.Taken
    }
    else -> {
      if (decision == SwipeStart.LetGo) state.movable = false
      if (state.claimed || claims) {
        state.claimed = true
        change.consume()
      }
      TakeOutcome.Continue
    }
  }
}

private suspend fun AwaitPointerEventScope.awaitSwipeTake(
  touch: SwipeTouch,
  config: SwipeGestureConfig,
): Boolean {
  val slop = viewConfiguration.touchSlop
  val state = SwipeTakeState(movable = touch.initiallyMovable)
  var outcome = TakeOutcome.Continue
  while (outcome == TakeOutcome.Continue) {
    val change = activeSwipeChange(awaitPointerEvent().changes, touch, state.claimed)
    outcome = if (change == null) TakeOutcome.Cancel else stepSwipeTake(change, touch, config, slop, state)
  }
  return outcome == TakeOutcome.Taken
}

private suspend fun PointerInputScope.queueSwipeGesture(config: SwipeGestureConfig) {
  val minFling = with(config.env.density) { MIN_FLING.toPx() }
  awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    if (down.type != PointerType.Touch) return@awaitEachGesture
    val coordinates = config.env.placed.coordinates?.takeIf { it.isAttached } ?: return@awaitEachGesture
    val downX = coordinates.localToWindow(down.position).x
    val allowed = config.canMove() && !config.env.inEdge(downX, coordinates.findRootCoordinates().size.width)
    if (!allowed && !config.claimSideways) return@awaitEachGesture
    val track =
      QueueSwipeTrack(downX, down.uptimeMillis, viewConfiguration.touchSlop, config.ways(), config.env.direction)
    val touch = SwipeTouch(down, coordinates, allowed, track)
    if (!awaitSwipeTake(touch, config)) return@awaitEachGesture
    val swipe = config.state() ?: return@awaitEachGesture
    val origin = config.from() ?: return@awaitEachGesture
    swipe.start()
    swipe.dragBy(track.travelled)
    var fling = 0f
    try {
      val ended = horizontalDrag(down.id) { change ->
        if (coordinates.isAttached) {
          val before = track.travelled
          touch.follow(change)
          swipe.dragBy(track.travelled - before)
        }
        change.consume()
      }
      if (ended) fling = track.releaseVelocity()
    } finally {
      swipe.release(fling, minFling, config.from() ?: origin)
    }
  }
}

@Composable
fun QueueSwipeHost(
  active: TabState,
  content: @Composable () -> Unit,
  tabs: TabsController = koinInject(),
  upNext: UpNextState = koinInject(),
  preload: @Composable (shown: TabState, neighbours: List<TabState>) -> Map<String, LoadedNeighbour> =
    { shown, near -> PreloadNeighbours(shown, near) },
  undo: ClosedTabUndo = koinInject(),
  state: QueueSwipeState = rememberQueueSwipeState(tabs, upNext, undo),
) {
  DisposableEffect(state) { onDispose { state.abandon() } }
  val goneInto = upNext.sortGoneInto
  val gOnly by upNext.gOnly.collectAsStateWithLifecycle()
  val queueIndex = tabs.queueIndex()
  val index = queueIndex.indexOf(active.id)
  val opener = tabs.openerOf(active)
  val returnTo = tabs.backReturnOf(active)
  val card = upNext.card
  val behind = upNext.behind()
  val previous = behind?.item
  val ahead = upNext.ahead()
  val next = (ahead as? Ahead.Item)?.item
  val pane = ahead as? Ahead.Pane
  val ways = swipeWays(behind, ahead)
  val overscroll = rememberOverscrollEffect()
  val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
  SideEffect {
    state.ways = ways
    state.overscroll = overscroll
    state.direction = direction
  }
  LaunchedEffect(active.id) { if (state.leaving != null && state.leaving != active.id) state.landed() }
  val loaded = preload(active, listOfNotNull(previous, next))
  val back = queueBack(
    cardUp = card != null,
    lonePost = active.backsLikeALonePost,
    previous = previous != null,
    opened = opener != null,
    sorting = goneInto == active.id && active.backStackSize == 1,
    deckWaiting = goneInto != null && active.backStackSize == 1,
    jumped = returnTo != null,
    keptRun = tabs.backLeavesTheRun(active.id),
  )
  val openQueuePage = LocalOpenTabList.current
  val backMove = when (back) {
    QueueBack.Previous -> QueueMove.Back
    QueueBack.Close -> QueueMove.Close
    QueueBack.Return -> if (active.backsLikeALonePost && returnTo === previous) QueueMove.Back else QueueMove.Return
    else -> null
  }
  val backTo = if (back == QueueBack.Return) returnTo else opener
  PlatformPredictiveBackHandler(
    enabled = back != QueueBack.Tab,
    onProgress = { if (backMove != null) state.pullBack(it, backMove) },
    onCancel = { if (backMove != null) state.springBack() },
    onBack = {
      when {
        backMove != null -> state.back(active.id, backMove)
        back == QueueBack.Deck -> upNext.backToSort()
        else -> upNext.backToRunOrigin().land(openQueuePage)
      }
    },
  )

  val backAction = behind?.action
  val actions = remember(backAction, ahead, upNext) {
    listOfNotNull(
      backAction?.let { CustomAccessibilityAction(it) { upNext.back(); true } },
      aheadAction(ahead) { upNext.forward() },
    )
  }
  val place = tabs.blockPlace(index)
  val findWords = if (card == null) tabs.findWords(upNext, ahead) else null
  val waysThroughFinds = SwipeWays(
    back = findWords?.passesFinds(forward = false) == true,
    forward = findWords?.passesFinds(forward = true) == true,
  )
  SideEffect { state.waysThroughFinds = waysThroughFinds }
  fun peekWords(tab: TabState, forward: Boolean): PeekWords {
    val source = tabs.sourceOf(tab)
    return when (card) {
      is UpNextCard.AtEnd -> PeekWords.of(tab, source)
      is UpNextCard.Found ->
        if (forward) PeekWords.onlyKind(tab) else PeekWords.of(tab, source, said = setOf(card.offer.name))
      null ->
        (if (forward) findWords?.peekOn(tab) else findWords?.peekBack(tab))
          ?: PeekWords.of(tab, source, leaving = leavingLabel(place).takeIf { tab.head != active.head })
    }
  }
  fun cardWords(title: String): PeekWords =
    if (waysThroughFinds.forward) PeekWords.EmptyCard else PeekWords(kind = null, title, leavingLabel(place))
  fun picturePeek(tab: TabState?, forward: Boolean): PicturePeek? {
    val route = tab?.top as? Route.Post ?: return null
    val picture = loaded[route.id]?.takeIf { !(gOnly && Rating.ofCode(it.post.rating) != Rating.G) }
    return PicturePeek(peekWords(tab, forward), picture)
  }
  val showsPost = card == null && active.top is Route.Post
  val previousPeek = picturePeek(previous.takeIf { showsPost }, forward = false)
  val nextPeek = picturePeek(next.takeIf { showsPost }, forward = true)
  val barInsets = rememberBarInsets()
  val closeLoaded = (next?.top as? Route.Post)?.let { loaded[it.id] }
  val closePeek = when {
    next != null -> ClosePeek(next.title, isSaidByThePill = waysThroughFinds.forward) {
      QueuePeek(
        next,
        loaded = closeLoaded,
        origin = null,
        gOnly = gOnly,
        barInsets = barInsets,
        words = peekWords(next, forward = true),
        forward = true,
        modifier = Modifier,
      )
    }
    else -> ahead.closePane(previous != null)?.let { closing ->
      ClosePeek(closing.title, isSaidByThePill = waysThroughFinds.forward) {
        CardPeek(cardWords(closing.title), Modifier)
      }
    }
  }
  val drawnBy = remember(state, active.id) { mutableStateOf(0) }
  val pictureSwipe = remember(state, active.id, previousPeek, nextPeek) {
    if (previousPeek == null && nextPeek == null) {
      null
    } else {
      QueuePictureSwipe(state, active.id, previousPeek, nextPeek, drawnBy)
    }
  }
  val showing by remember(state, active.id) { derivedStateOf { state.offsetFor(active.id).sign } }
  val hostInsets by rememberUpdatedState(WindowInsets.systemGestures)
  val hostDensity = LocalDensity.current
  val hostDirection = LocalLayoutDirection.current
  val hostPlaced = rememberCoordinatesSlot()
  Box(
    Modifier
      .fillMaxSize()
      .onSizeChanged { state.width = it.width }
      .onGloballyPositioned { hostPlaced.coordinates = it }
      .pointerInput(state, hostDensity, hostDirection) {
        queueSwipeGesture(
          SwipeGestureConfig(
            env = SwipeEnvironment(hostPlaced, hostDensity, hostDirection) { hostInsets },
            canMove = { state.isSettlingCommit },
            claimSideways = false,
            ways = { SwipeWays.Both },
            state = { state },
            from = { tabs.active.value },
          ),
        )
      }
      .clipToBounds(),
  ) {
    val pictureSide = pictureSwipe?.drawn == true &&
      ((showing > 0f && previousPeek != null) || (showing < 0f && nextPeek != null))
    val neighbour = when {
      pictureSide -> null
      showing > 0f -> if (state.closing && backTo != null) backTo else previous
      showing < 0f -> next
      else -> null
    }
    val peekLayer = Modifier.graphicsLayer {
      val offset = state.offsetFor(active.id)
      translationX = (offset - showing * state.width) * state.direction
    }
    if (neighbour != null) {
      val route = neighbour.top as? Route.Post
      QueuePeek(
        neighbour,
        loaded = route?.let { loaded[it.id] },
        origin = route?.let { postOriginLabel(neighbour, it, tabs) },
        gOnly = gOnly,
        barInsets = barInsets,
        words = peekWords(neighbour, forward = showing < 0f),
        forward = showing < 0f,
        modifier = peekLayer,
      )
    } else if (!pictureSide && showing < 0f && pane != null) {
      CardPeek(cardWords(pane.title), peekLayer)
    }
    val description = findWords?.paneTitle(active) ?: queueItemDescription(
      queueIndex.countedPosition(index),
      queueIndex.countedItems,
      active,
      tabs.sourceOf(active),
      place = place,
      next = ahead.title,
    )
    Box(
      Modifier
        .fillMaxSize()
        .graphicsLayer {
          translationX = (state.offsetFor(active.id) - (pictureSwipe?.offset() ?: 0f)) * state.direction
        }
        .overscroll(overscroll)
        .semantics {
          if (card == null) {
            paneTitle = description
            customActions = actions
          }
        },
    ) {
      CompositionLocalProvider(
        LocalQueueSwipe provides state,
        LocalQueueActions provides actions,
        LocalQueuePictureSwipe provides pictureSwipe,
        LocalQueueClosePeek provides closePeek,
        LocalBarInsets provides barInsets,
      ) {
        when (card) {
          is UpNextCard.AtEnd -> CardPage(active.id) { UpNextCardView(state = upNext) }
          is UpNextCard.Found -> CardPage(active.id) {
            BlockFindsCard(upNext, contentPadding = LocalChromePadding.current)
          }
          null -> content()
        }
      }
    }
  }
}

@Composable
private fun CardPage(from: TabId, card: @Composable () -> Unit) {
  Box(Modifier.fillMaxSize().queueSwipe(enabled = true, from = from)) { card() }
}

internal const val PREVIOUS_ITEM = "Previous queue item"
internal const val NEXT_ITEM = "Next queue item"

internal fun backToLabel(title: String) = "Back to $title"

@Composable
private fun QueuePeek(
  tab: TabState,
  loaded: LoadedNeighbour?,
  origin: String?,
  gOnly: Boolean,
  barInsets: BarInsets,
  words: PeekWords,
  forward: Boolean,
  modifier: Modifier,
) {
  Box(modifier.fillMaxSize()) {
    if (loaded != null && !(gOnly && Rating.ofCode(loaded.post.rating) != Rating.G)) {
      LonePostPeek(
        loaded.post,
        loaded.picture,
        origin?.let { PostOrigin(it, (tab.top as? Route.Post)?.originTags.orEmpty()) {} },
        barInsets,
      )
    } else {
      TextPeek(isPost = tab.top is Route.Post, words)
    }
    if (words.leaving != null) LeavingEdge(words.leaving, forward)
  }
}

@Composable
internal fun BoxScope.LeavingEdge(label: String, forward: Boolean) {
  val colors = MaterialTheme.colorScheme
  val edge = if (forward) Alignment.TopStart else Alignment.TopEnd
  Box(Modifier.matchParentSize().semantics { hideFromAccessibility() }) {
    Box(
      Modifier
        .align(if (forward) Alignment.CenterStart else Alignment.CenterEnd)
        .fillMaxHeight()
        .width(3.dp)
        .background(colors.primary),
    )
    Surface(
      shape = RoundedCornerShape(8.dp),
      color = colors.primaryContainer,
      contentColor = colors.onPrimaryContainer,
      modifier = Modifier
        .align(edge)
        .fillMaxHeight(LEAVING_LABEL_TOP)
        .wrapContentHeight(Alignment.Bottom)
        .padding(horizontal = 12.dp),
    ) {
      Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
      )
    }
  }
}

private const val LEAVING_LABEL_TOP = 0.33f

@Composable
private fun TextPeek(isPost: Boolean, words: PeekWords) {
  Box(
    Modifier
      .fillMaxSize()
      .background(if (isPost) Color.Black else MaterialTheme.colorScheme.surface)
      .then(if (isPost) Modifier else Modifier.padding(LocalChromePadding.current))
      .semantics { hideFromAccessibility() },
    contentAlignment = Alignment.Center,
  ) {
    PeekText(words, color = if (isPost) Color.White else MaterialTheme.colorScheme.onSurface)
  }
}

@Composable
internal fun PeekText(words: PeekWords, color: Color) {
  Column(
    Modifier.padding(horizontal = 32.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    if (words.kind != null) {
      Text(words.kind, style = MaterialTheme.typography.labelLarge, color = color.copy(alpha = 0.7f))
    }
    if (words.title != null) {
      Text(
        words.title,
        style = MaterialTheme.typography.titleLarge,
        color = color,
        textAlign = TextAlign.Center,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun CardPeek(words: PeekWords, modifier: Modifier) {
  Box(modifier.fillMaxSize()) {
    TextPeek(isPost = false, words)
    if (words.leaving != null) LeavingEdge(words.leaving, forward = true)
  }
}

internal fun kindLabel(tab: TabState, source: TabState?): String = when (tab.kind) {
  QueueKind.KeptPost -> source?.let { "Kept · from ${it.title}" } ?: "Kept post"
  QueueKind.KeptBook -> source?.let { "Kept book · from ${it.title}" } ?: "Kept book"
  QueueKind.Source -> "Source"
  QueueKind.Feed -> "Feed"
  QueueKind.Other -> "Queue item"
}

internal fun queueItemDescription(
  position: Int,
  count: Int,
  tab: TabState,
  source: TabState?,
  place: BlockPlace? = null,
  next: String? = null,
): String {
  if (place is BlockPlace.Kept) {
    return buildString {
      append("Queue item $position of $count, ${place.spoken} from ${place.source}")
      append(place.closedSuffix)
      append(blockEndSpoken(place, next))
    }
  }
  val follow = (place as? BlockPlace.Head)?.let { ", ${it.follow}" }.orEmpty()
  if (tab.kind == QueueKind.Feed) {
    val where = if (position <= 0) "first" else "after $position ${if (position == 1) "item" else "items"}"
    return "Queue, feed ${tab.title}, $where$follow"
  }
  if (place is BlockPlace.Head) return "Queue item $position of $count, source ${tab.title}$follow"
  val what = when (tab.kind) {
    QueueKind.KeptPost -> source?.let { "kept post from ${it.title}" } ?: "kept post, ${tab.title}"
    QueueKind.KeptBook -> source?.let { "kept book ${tab.title} from ${it.title}" } ?: "kept book, ${tab.title}"
    QueueKind.Source -> "source ${tab.title}"
    QueueKind.Feed -> "feed ${tab.title}"
    QueueKind.Other -> tab.title
  }
  return "Queue item $position of $count, $what"
}
