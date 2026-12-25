package dev.marzahn.sankaku.features.grid

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("viewer")
class ViewerOnScreenTest {
  private val a = ShownPost("a", index = 0, opening = 1)
  private val b = ShownPost("b", index = 1, opening = 2)

  private fun closing(overTouchGrid: Boolean = true) =
    ViewerOnScreen(overTouchGrid) { true }.apply { current.state.targetState = false }

  @Test
  fun thePostMidCloseOpensInItsOwnCard() {
    val viewer = closing()
    val card = viewer.current
    viewer.open("a", closing = a)
    assertEquals(listOf(card), viewer.cards)
  }

  @Test
  fun anotherPostMidCloseOpensInANewCardAboveTheClosingOne() {
    val viewer = closing()
    val card = viewer.current
    viewer.open("b", closing = a)
    assertEquals(listOf(card, viewer.current), viewer.cards)
    assertNotSame(card, viewer.current)
    assertEquals(false, viewer.current.state.currentState)
    assertTrue(card.layer(1f) < viewer.current.layer(-1f), "the closing card isn't wholly under the new one")
  }

  @Test
  @Tag("heavy")
  fun aCardStillLandingComesBackAboveTheOneThatReplacedIt() = runComposeUiTest {
    mainClock.autoAdvance = false
    var isOpen by mutableStateOf(true)
    val viewer = ViewerOnScreen(overTouchGrid = true) { isOpen }
    setContent {
      SharedTransitionLayout {
        ViewerVisibility(viewer) { _ ->
          transition.animateFloat({ spring(stiffness = Spring.StiffnessVeryLow) }) { it.ordinal.toFloat() }
        }
      }
    }
    fun close() {
      runOnIdle { isOpen = false }
      mainClock.advanceTimeBy(REOPEN_AFTER_MS)
    }
    fun open(id: String, closing: ShownPost) {
      runOnIdle {
        viewer.open(id, closing)
        isOpen = true
      }
      mainClock.advanceTimeBy(REOPEN_AFTER_MS)
    }
    val card = viewer.current
    close()
    open("b", closing = a)
    val other = viewer.current
    close()
    assertTrue(card.closing, "the first card landed before its post was tapped again")
    assertTrue(other.closing, "the second card landed before the first post was tapped again")
    open("a", closing = b)
    assertEquals(listOf(other, card), viewer.cards)
    assertNull(card.replacedAs)
    assertTrue(other.layer(1f) < card.layer(-1f), "the card that came back isn't wholly above the other")
  }

  @Test
  fun aCardIsAtFullSizeUntilItsCloseMovesIt() {
    val share = mutableStateOf(1f)
    val card = ViewerOnScreen(overTouchGrid = true) { true }.current
    assertFalse(card.atFullSize, "a card that was never drawn holds the grid")
    card.openShare = share
    assertTrue(card.atFullSize)
    card.state.targetState = false
    assertTrue(card.atFullSize, "the grid scrolls before the close has moved the card")
    share.value = 0.99f
    assertFalse(card.atFullSize, "a moving card still holds the grid")
  }

  @Test
  fun aCardAlreadyOpenWhenTheScreenIsComposedHoldsTheGridOnceItIsDrawn() {
    val card = ViewerCard(startOpen = true)
    val held by derivedStateOf { card.atFullSize }
    assertFalse(held, "a card that was never drawn holds the grid")
    card.openShare = mutableStateOf(1f)
    assertTrue(held, "the grid scrolls under the whole card")
  }

  @Test
  fun aFadingCardShowsOnePictureOfAPostThatMoves() {
    val fade = closing().current.fade
    fade.movingPicture("a", drawn = true)
    assertEquals(1f, fade.cellPictureAlpha("a"), "the cell's picture is hidden before the fade")
    fade.follow(mutableStateOf(0.5f))
    assertEquals(0f, fade.cellPictureAlpha("a"), "the cell's picture shows through the moving one")
    assertEquals(0.5f, fade.cellPictureAlpha("b"))
  }

  @Test
  fun aFadingCardShowsTheCellsPictureOnceTheMovingOneIsGone() {
    val fade = closing().current.fade
    fade.movingPicture("a", drawn = true)
    fade.movingPicture("a", drawn = false)
    fade.follow(mutableStateOf(0.5f))
    assertEquals(0.5f, fade.cellPictureAlpha("a"), "the card fades with no picture")
  }

  @Test
  fun aLandingCardFollowsItsOwnPostWhenTheListIsReplaced() {
    val viewer = closing()
    val landing = viewer.current
    viewer.open("b", closing = a)
    fun shownBy(card: ViewerCard, ids: List<String>) =
      card.content(CardContent(b, onShow = {}, onClose = {}), ids.size) { ids[it] }?.post?.let { it.id to it.index }
    assertEquals("a" to 2, shownBy(landing, listOf("x", "b", "a")))
    assertEquals("b" to 1, shownBy(viewer.current, listOf("x", "b", "a")))
    assertNull(shownBy(landing, listOf("x", "b")), "the landing card draws another post")
    assertNull(shownBy(landing, emptyList()))
  }

  @Test
  fun aLandingCardNeitherStepsNorClosesTheViewer() {
    val viewer = closing()
    val landing = viewer.current
    val calls = mutableListOf<String>()
    val steering = CardContent(b, onShow = { calls += "show $it" }, onClose = { calls += "close" })
    val ids = listOf("a", "b")
    val beforeTheTap = checkNotNull(landing.content(steering, ids.size) { ids[it] })
    viewer.open("b", closing = a)
    beforeTheTap.onShow(0)
    beforeTheTap.onClose()
    assertEquals(emptyList(), calls)
    checkNotNull(viewer.current.content(steering, ids.size) { ids[it] }).onClose()
    assertEquals(listOf("close"), calls)
  }

  @Test
  fun aPostTappedBeforeTheCloseTakesEffectIsNotClosedByIt() {
    val viewer = ViewerOnScreen(overTouchGrid = true) { true }
    val leaving = viewer.current
    val calls = mutableListOf<String>()
    val steering = CardContent(a, onShow = {}, onClose = { calls += "close" })
    val beforeTheTap = checkNotNull(leaving.content(steering, count = 2) { listOf("a", "b")[it] })
    leaving.leave()
    viewer.open("b", closing = a)
    beforeTheTap.onClose()
    assertEquals(emptyList(), calls, "the earlier post's close shut the tapped one")
    assertEquals(listOf(leaving, viewer.current), viewer.cards, "the tapped post took over the closing card")
    assertFalse(viewer.current.closing)
  }

  @Test
  fun aPostClosedWhileStillOpeningKeepsItsCardWhenAnotherIsTapped() {
    val viewer = ViewerOnScreen(overTouchGrid = true) { false }
    viewer.open("a", closing = ShownPost(id = null, index = 0, opening = 0))
    val leaving = viewer.current
    leaving.leave()
    viewer.open("b", closing = a)
    assertEquals(listOf(leaving, viewer.current), viewer.cards, "the tapped post took over the closing card")
    assertSame(a, leaving.replacedAs)
    assertFalse(viewer.current.closing)
  }

  @Test
  fun aLeavingPostTappedAgainNoLongerLeaves() {
    val viewer = ViewerOnScreen(overTouchGrid = true) { true }
    val card = viewer.current
    card.leave()
    viewer.open("a", closing = a)
    assertSame(card, viewer.current)
    assertFalse(card.leaving, "the close that was on its way shuts the post again")
  }

  @Test
  fun aCloseCutShortWhileItWaitsStillCloses() = runBlocking(SteadyFrames()) {
    val card = ViewerCard(startOpen = true)
    var closed = false
    val leave = card.leave()
    val waiting = launch(start = CoroutineStart.UNDISPATCHED) {
      card.closeOnceAttached(leave, onClose = { closed = true }) { awaitCancellation() }
    }
    assertFalse(closed, "the post closed before it was ready")
    waiting.cancelAndJoin()
    assertTrue(closed, "the post stays open but no longer takes Back")
  }

  @Test
  fun aCloseStillWaitingWhenItsPostIsReopenedLeavesTheNextCloseAlone() = runBlocking(SteadyFrames()) {
    val card = ViewerCard(startOpen = true)
    var closes = 0
    val firstLeave = card.leave()
    val firstClose = launch(start = CoroutineStart.UNDISPATCHED) {
      card.closeOnceAttached(firstLeave, onClose = { closes++ }) { awaitCancellation() }
    }
    card.reopen()
    val nextLeave = card.leave()
    firstClose.cancelAndJoin()
    assertEquals(0, closes, "the earlier close shut the post before the next one was ready")
    card.closeOnceAttached(nextLeave, onClose = { closes++ })
    assertEquals(1, closes)
  }

  @Test
  fun aReopenedCardIsUncutOnceTheCutIsBackUp() {
    val card = closing().current
    card.grid.top = 300f
    card.top = 400f
    card.cutAtGridTop()
    card.reopen()
    assertEquals(300f, card.cutAt)
    runBlocking(SteadyFrames()) { card.moveCut(spring()) }
    card.grid.top = 380f
    assertNull(card.cutAt)
  }

  @Test
  fun offTouchTheClosingCardGoesAtOnce() {
    val viewer = closing(overTouchGrid = false)
    val card = viewer.current
    viewer.open("b", closing = a)
    assertEquals(1, viewer.cards.size)
    assertNotSame(card, viewer.current)
  }

  @Test
  @Tag("heavy")
  fun theClipAlreadyHandedOutMovesWithTheCard() = runComposeUiTest {
    val clip = CardClip(card = null, corner = 8.dp)
    val handedOut = clip.moveTo(Rect(0f, 400f, 100f, 600f), Density(1f))
    clip.moveTo(Rect(0f, 350f, 100f, 550f), Density(1f))
    assertEquals(Rect(0f, 350f, 100f, 550f), handedOut.getBounds())
  }

  @Test
  @Tag("heavy")
  fun theClipEndsAtTheGridsTop() = runComposeUiTest {
    val card = closing().current
    card.grid.top = 300f
    card.top = 300f
    card.cutAtGridTop()
    val clip = CardClip(card, corner = 8.dp).moveTo(Rect(0f, 200f, 100f, 500f), Density(1f))
    assertEquals(Rect(0f, 300f, 100f, 500f), clip.getBounds())
  }

  @Test
  fun aCardUnderTheGridsTopIsCutThereAtOnce() {
    val card = closing().current
    card.grid.top = 300f
    card.top = 400f
    card.cutAtGridTop()
    assertEquals(300f, card.cutAt)
  }

  @Test
  fun aCardAboveTheGridsTopIsCutFromItsOwnTop() {
    val card = closing().current
    card.grid.top = 300f
    card.top = 120f
    card.cutAtGridTop()
    assertEquals(120f, card.cutAt)
  }

  @Test
  fun theDimmingGoesOnFromWhatTheDragLeftOfIt() {
    val viewer = closing()
    viewer.current.pulledShare = { 0.25f }
    viewer.open("b", closing = a)
    assertEquals(0.75f, viewer.grid.dimming.value)
  }

  private class SteadyFrames : MonotonicFrameClock {
    private var now = 0L

    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
      now += FRAME_NANOS
      return onFrame(now)
    }
  }

  private class Shown(val remembered: Any, val progress: Float)

  private fun reopenMidClose(next: String): Pair<Shown, Shown> {
    var result: Pair<Shown, Shown>? = null
    runComposeUiTest {
      mainClock.autoAdvance = false
      var openId by mutableStateOf<String?>(null)
      val onScreen = ViewerOnScreen(overTouchGrid = false) { openId != null }
      var sharedId: String? = null
      var shown: Shown? = null
      fun open(id: String) {
        onScreen.open(id, closing = ShownPost(sharedId, index = 0, opening = 0))
        sharedId = id
        openId = id
      }
      setContent {
        SharedTransitionLayout {
          ViewerVisibility(onScreen) { _ ->
            val remembered = remember { Any() }
            val progress by transition.animateFloat({ tween(SPRING_MS, easing = LinearEasing) }) {
              if (it == EnterExitState.Visible) 1f else 0f
            }
            shown = Shown(remembered, progress)
          }
        }
      }
      runOnIdle { open("a") }
      mainClock.advanceTimeBy(SPRING_MS * 2L)
      runOnIdle { openId = null }
      mainClock.advanceTimeBy(REOPEN_AFTER_MS)
      val before = shown!!
      assertTrue(before.progress in 0.1f..0.9f, "not mid-close at the tap: ${before.progress}")
      runOnIdle { open(next) }
      mainClock.advanceTimeByFrame()
      result = before to shown
    }
    return result!!
  }

  @Test
  @Tag("heavy")
  fun anotherPostMidCloseOpensAfresh() {
    val (before, after) = reopenMidClose("b")
    assertNotSame(before.remembered, after.remembered)
    assertTrue(after.progress < before.progress, "the opening went on from ${before.progress} to ${after.progress}")
  }

  @Test
  @Tag("heavy")
  fun theSamePostMidCloseTurnsRound() {
    val (before, after) = reopenMidClose("a")
    assertSame(before.remembered, after.remembered)
    assertTrue(
      after.progress > before.progress - 0.05f,
      "the opening restarted from ${before.progress} to ${after.progress}",
    )
  }

  private companion object {
    const val SPRING_MS = 1_000
    const val REOPEN_AFTER_MS = 200L
    const val FRAME_NANOS = 16_000_000L
  }
}
