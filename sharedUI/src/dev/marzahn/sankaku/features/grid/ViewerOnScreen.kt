package dev.marzahn.sankaku.features.grid

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.round
import dev.marzahn.sankaku.shell.LocalCoverChrome
import dev.marzahn.sankaku.shell.isGoing
import dev.marzahn.sankaku.ui.components.effectsSpec
import dev.marzahn.sankaku.ui.components.spatialFadeSpec
import dev.marzahn.sankaku.ui.components.spatialSpec

internal class ShownPost(val id: String?, val index: Int, val opening: Int)

@Stable
internal class TurningValue(start: Float) {
  var value by mutableFloatStateOf(start)
    private set

  private var velocity = 0f
  private var run: Any? = null

  fun restartFrom(value: Float) {
    run = null
    velocity = 0f
    this.value = value
  }

  suspend fun turnTo(target: Float, spec: FiniteAnimationSpec<Float>) {
    val current = Any()
    run = current
    animate(value, target, velocity, spec) { value, velocity ->
      if (run === current) {
        this.value = value
        this.velocity = velocity
      }
    }
  }
}

internal class CardContent(val post: ShownPost, val onShow: (page: Int) -> Unit, val onClose: () -> Unit)

@Stable
internal class GridUnderViewer(private val isViewerOpen: () -> Boolean) {
  val viewerOpen: Boolean get() = isViewerOpen()
  var top by mutableFloatStateOf(0f)
  var statusBarBottom by mutableFloatStateOf(0f)
  val dimming = TurningValue(if (viewerOpen) 1f else 0f)
}

@Stable
internal class CardFade {
  private var shownShare by mutableStateOf<State<Float>?>(null)
  private var movingPictures by mutableStateOf(emptySet<String>())
  val alpha: Float get() = shownShare?.value ?: 1f
  val hidesPictureInPlace: Boolean get() = alpha < 1f

  fun follow(share: State<Float>) {
    shownShare = share
  }

  fun end() {
    shownShare = null
  }

  fun movingPicture(id: String, drawn: Boolean) {
    movingPictures = if (drawn) movingPictures + id else movingPictures - id
  }

  fun cellPictureAlpha(id: String): Float = if (hidesPictureInPlace && id in movingPictures) 0f else alpha
}

private enum class CutLine { GridTop, WindowTop }

internal class Leave

@Stable
internal class ViewerCard(startOpen: Boolean, val grid: GridUnderViewer = GridUnderViewer { startOpen }) {
  val state = MutableTransitionState(startOpen)
  private var currentLeave by mutableStateOf<Leave?>(null)
  val leaving: Boolean get() = currentLeave != null
  val landed: Boolean get() = state.isIdle && !state.currentState
  val closing: Boolean get() = !landed && (leaving || !state.targetState)

  var replacedAs by mutableStateOf<ShownPost?>(null)
    private set
  var cardsAbove by mutableIntStateOf(0)
  var top by mutableFloatStateOf(0f)
  var pulledShare: () -> Float = NotPulled
  var cellInGrid by mutableStateOf(true)
  var openShare: State<Float>? = null
  val atFullSize: Boolean get() = state.currentState && (openShare?.value ?: 0f) >= 1f

  val fade = CardFade()

  private var cutLine by mutableStateOf<CutLine?>(null)
  private val aboveGridTop = TurningValue(0f)
  val cutAt: Float? get() = if (cutLine == null) null else grid.top - aboveGridTop.value
  val marksCutAt: Float get() = maxOf(grid.statusBarBottom, cutAt ?: 0f)

  fun layer(z: Float): Float = z - cardsAbove * LAYERS_PER_CARD

  private val steersViewer: Boolean get() = replacedAs == null && grid.viewerOpen

  fun content(viewer: CardContent, count: Int, idAt: (Int) -> String?): CardContent? {
    val post = replacedAs ?: viewer.post
    val index = followedIndex(post.index, post.id, count, idAt)?.takeIf { it < count } ?: return null
    return CardContent(
      ShownPost(post.id, index, post.opening),
      onShow = { if (steersViewer) viewer.onShow(it) },
      onClose = { if (steersViewer) viewer.onClose() },
    )
  }

  fun settle() {
    fade.end()
    cutLine = null
  }

  fun cutAtGridTop() {
    if (landed || cutLine == CutLine.GridTop) return
    val highest = if (cutLine == null) Float.POSITIVE_INFINITY else aboveGridTop.value
    aboveGridTop.restartFrom((grid.top - top).coerceIn(0f, highest))
    cutLine = CutLine.GridTop
  }

  fun replace(by: ShownPost) {
    replacedAs = by
    cutAtGridTop()
  }

  fun leave(): Leave = Leave().also { currentLeave = it }

  suspend fun closeOnceAttached(leave: Leave, onClose: () -> Unit, awaitReady: suspend () -> Unit = {}) {
    try {
      repeat(2) { withFrameNanos {} }
      awaitReady()
    } finally {
      if (currentLeave === leave) onClose()
    }
  }

  fun reopen() {
    currentLeave = null
    replacedAs = null
    if (cutLine != null) cutLine = CutLine.WindowTop
  }

  fun restartDimming() {
    grid.dimming.restartFrom(if (landed) 0f else grid.dimming.value * (1f - pulledShare()))
    pulledShare = NotPulled
  }

  suspend fun moveCut(spec: FiniteAnimationSpec<Float>) {
    when (cutLine) {
      CutLine.GridTop -> aboveGridTop.turnTo(0f, spec)
      CutLine.WindowTop -> {
        aboveGridTop.turnTo(grid.top, spec)
        if (cutLine == CutLine.WindowTop) cutLine = null
      }
      null -> Unit
    }
  }

  @Composable
  fun Motion(visibility: AnimatedVisibilityScope) {
    if (replacedAs == null) {
      val dimming = effectsSpec<Float>(slow = grid.viewerOpen)
      LaunchedEffect(grid.viewerOpen) { grid.dimming.turnTo(if (grid.viewerOpen) 1f else 0f, dimming) }
    }
    val cutting = effectsSpec<Float>()
    LaunchedEffect(cutLine) { moveCut(cutting) }
    val fading = spatialFadeSpec<Float>()
    val share = visibility.transition.animateFloat({ fading }, label = "card whose cell scrolled away") {
      if (it == EnterExitState.Visible || cellInGrid) 1f else 0f
    }
    SideEffect { fade.follow(share) }
  }

  private companion object {
    val NotPulled = { 0f }
    const val LAYERS_PER_CARD = 3f
  }
}

@Stable
internal class ViewerOnScreen(val overTouchGrid: Boolean, isOpen: () -> Boolean) {
  val grid = GridUnderViewer(isOpen)

  var cards by mutableStateOf(listOf(ViewerCard(startOpen = isOpen(), grid)))
    private set
  val current: ViewerCard get() = cards.last()

  fun open(id: String?, closing: ShownPost) {
    val last = current
    last.restartDimming()
    if (last.closing && id != closing.id) last.replace(closing)
    val again = landing(id) ?: last.takeUnless { it.landed || it.replacedAs != null }
    val opened = again ?: ViewerCard(startOpen = false, grid)
    opened.reopen()
    opened.state.targetState = true
    val landing = if (overTouchGrid) cards.filter { it !== opened && it.isLandingAlone } else emptyList()
    stack(landing + opened)
  }

  fun cardOver(id: String, sharedId: String?): ViewerCard? = if (id == sharedId) current else landing(id)

  fun dropLanded() {
    if (cards.any { it !== current && it.landed }) stack(cards.filter { it === current || !it.landed })
  }

  private val ViewerCard.isLandingAlone: Boolean get() = replacedAs?.id != null && !landed

  private fun landing(id: String?): ViewerCard? = cards.firstOrNull { it.replacedAs?.id == id && it.isLandingAlone }

  private fun stack(cards: List<ViewerCard>) {
    cards.forEachIndexed { index, card -> card.cardsAbove = cards.lastIndex - index }
    this.cards = cards
  }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun SharedTransitionScope.ViewerVisibility(
  onScreen: ViewerOnScreen,
  content: @Composable AnimatedVisibilityScope.(ViewerCard) -> Unit,
) {
  val current = onScreen.current
  current.state.targetState = onScreen.grid.viewerOpen
  val coverChrome = LocalCoverChrome.current
  for (card in onScreen.cards) {
    key(card) {
      val coverWhileCurrent: (Boolean) -> Unit = remember(card, coverChrome) {
        { covers -> if (card.replacedAs == null) coverChrome(covers) }
      }
      AnimatedVisibility(
        visibleState = card.state.also { if (card !== current) it.targetState = false },
        enter = EnterTransition.None,
        exit = ExitTransition.None,
      ) {
        CompositionLocalProvider(LocalCoverChrome provides coverWhileCurrent) { content(card) }
      }
    }
  }
  if (onScreen.cards.any { it !== current && it.landed }) SideEffect { onScreen.dropLanded() }
  if (current.landed && !isTransitionActive) SideEffect { current.settle() }
}

@Composable
internal fun Transition<EnterExitState>.viewerProgress(): State<Float> {
  val open = spatialSpec<Float>(slow = true)
  val close = spatialSpec<Float>()
  return animateFloat({ if (isGoing) close else open }, label = "viewer progress") {
    if (it == EnterExitState.Visible) 1f else 0f
  }
}

internal class CellPlace {
  private var at: Offset? = null

  fun stay(card: ViewerCard, scope: LayoutCoordinates, cell: LayoutCoordinates, inGrid: Boolean): Offset {
    val here = scope.localPositionOf(cell)
    card.cellInGrid = inGrid
    if (inGrid) at = here
    return at?.let { it - here } ?: Offset.Zero
  }
}

@OptIn(ExperimentalSharedTransitionApi::class)
internal fun Modifier.staysWhereItLeftTheGrid(
  scope: SharedTransitionScope,
  card: ViewerCard?,
  place: CellPlace,
  inGrid: () -> Boolean,
): Modifier = if (card == null) this else placedBy { content, lookingAhead ->
  val cell = coordinates
  if (!lookingAhead || cell == null || !card.closing) {
    content.place(0, 0)
  } else {
    val root = with(scope) { lookaheadScopeCoordinates }
    val stay = place.stay(card, root, cell, inGrid())
    withMotionFrameOfReferencePlacement { content.place(stay.round()) }
  }
}

@OptIn(ExperimentalSharedTransitionApi::class)
internal fun Modifier.placedInOverlay(scope: SharedTransitionScope, onPlaced: Density.(Rect) -> Unit): Modifier =
  placedBy { content, lookingAhead ->
    coordinates?.takeUnless { lookingAhead }?.let {
      onPlaced(with(scope) { lookaheadScopeCoordinates }.localBoundingBoxOf(it, clipBounds = false))
    }
    content.place(0, 0)
  }

private fun Modifier.placedBy(
  place: Placeable.PlacementScope.(content: Placeable, lookingAhead: Boolean) -> Unit,
): Modifier = layout { measurable, constraints ->
  val content = measurable.measure(constraints)
  layout(content.width, content.height) { place(content, isLookingAhead) }
}

@OptIn(ExperimentalSharedTransitionApi::class)
internal fun Modifier.movesClip(scope: SharedTransitionScope, clip: CardClip): Modifier =
  placedInOverlay(scope) { clip.moveTo(it, density = this) }

internal fun Modifier.fadesWith(
  card: ViewerCard?,
  alphaOf: (CardFade) -> Float = CardFade::alpha,
): Modifier = if (card == null) this else graphicsLayer { alpha = alphaOf(card.fade) }

internal fun Modifier.cutWith(
  card: ViewerCard?,
  lineOf: (ViewerCard) -> Float? = ViewerCard::cutAt,
): Modifier = if (card == null) this else drawWithContent {
  val line = lineOf(card)
  if (line == null) drawContent() else clipRect(top = line - card.top) { this@drawWithContent.drawContent() }
}

@Composable
internal fun rememberCardClip(card: ViewerCard?, corner: Dp): CardClip = remember { CardClip(card, corner) }.also {
  it.card = card
  it.corner = corner
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Stable
internal class CardClip(card: ViewerCard?, corner: Dp) : SharedTransitionScope.OverlayClip {
  var card by mutableStateOf(card)
  var corner by mutableStateOf(corner)
  private val path = Path()

  override fun getClipPath(
    sharedContentState: SharedTransitionScope.SharedContentState,
    bounds: Rect,
    layoutDirection: LayoutDirection,
    density: Density,
  ): Path = moveTo(bounds, density)

  fun moveTo(bounds: Rect, density: Density): Path {
    path.reset()
    path.addRoundRect(RoundRect(bounds, CornerRadius(with(density) { corner.toPx() })))
    val cutAt = card?.cutAt
    if (cutAt != null && cutAt > bounds.top) {
      val below = Path().apply { addRect(bounds.copy(top = minOf(cutAt, bounds.bottom))) }
      path.op(path, below, PathOperation.Intersect)
    }
    return path
  }
}
