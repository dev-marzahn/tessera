package dev.marzahn.sankaku.features.grid

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.jupiter.api.Tag

@Tag("heavy")
@Tag("viewer")
class InterruptedCloseTest {
  @Test
  fun aTapOnAnotherPostLetsTheClosingCardLandBeforeItGoes() = closingUnderTheChrome {
    val closing = lowestCard()
    tap(onCell(ANOTHER_CELL))
    frames(1)
    assertTrue(shown)
    assertEquals(ANOTHER_CELL, shownIndex)
    assertEquals(1, landingCards(), "the closing card went as the tap landed")
    framesUntil(SETTLE_FRAMES) { landingCards() == 0 }
    assertEquals(0, landingCards(), "the closing card stayed")
    assertTrue(closing.landed)
    assertEquals(gridTop(), closing.top, 1f)
  }

  @Test
  fun aLandingCardWhosePostLeavesTheListGoesWithoutShowingAnother() = closingUnderTheChrome {
    tap(onCell(ANOTHER_CELL))
    frames(1)
    assertEquals(1, landingCards())
    replacePosts(ViewerPosts.gridful.drop(OPENED_CELL + 1))
    frames(1)
    assertEquals(0, landingCards(), "the closing card shows another post")
    framesUntil(SETTLE_FRAMES) { cards() == 1 }
    assertEquals(1, cards(), "the closing card stayed")
    assertTrue(shown, "the open post went with it")
  }

  @Test
  fun whileTheGridScrollsTheCardFollowsItsCellAndIsCutAtTheGridsTop() = closingUnderTheChrome {
    val closing = lowestCard()
    val finger = press(onCell(ANOTHER_CELL))
    var framesScrolled = 0
    repeat(SCROLL_MOVES) {
      finger.scrollBy(Offset(0f, -SCROLL_STEP))
      if (!gridScrolled()) return@repeat
      framesScrolled++
      val cutAt = checkNotNull(closing.cutAt) { "the grid scrolled under a card that isn't cut" }
      if (framesScrolled > FRAMES_TO_CUT_DOWN) assertEquals(gridTop(), cutAt, 1f)
    }
    assertTrue(framesScrolled > FRAMES_TO_CUT_DOWN, "the grid scrolled for only $framesScrolled frames")
    framesUntil(SETTLE_FRAMES) { closing.landed }
    assertTrue(closing.top < gridTop() - SCROLL_STEP, "the card stopped at the grid's top: ${closing.top}")
    assertEquals(cellTop(CELL_BESIDE_IT), closing.top, 2f)
  }

  @Test
  fun aCardWhoseCellScrollsAwayFadesOutAndGoes() = closingUnderTheChrome {
    val closing = lowestCard()
    scrollTheCellAway()
    frames(FRAMES_INTO_THE_FADE)
    assertTrue(closing.fade.alpha in 0.01f..0.99f, "the card isn't fading: ${closing.fade.alpha}")
    var faintest = closing.fade.alpha
    framesUntil(SETTLE_FRAMES) {
      faintest = minOf(faintest, closing.fade.alpha)
      closing.landed
    }
    assertTrue(closing.landed, "the card stayed")
    assertEquals(0f, faintest, 0.05f)
  }

  @Test
  fun aCellThatComesBackAfterItsCardFadedOutStaysInFullWhenAnotherPictureMoves() = closingUnderTheChrome {
    val closing = lowestCard()
    val finger = scrollTheCellAway()
    framesUntil(SETTLE_FRAMES) { closing.landed }
    repeat(SCROLL_MOVES) { finger.scrollBy(Offset(0f, FAST_SCROLL_STEP)) }
    finger.lift()
    frames(SETTLE_FRAMES)
    assertFalse(gridScrolled(), "the cell isn't back")
    movePictureElsewhere()
    assertSame(closing, lowestCard())
    assertEquals(1f, closing.fade.alpha, "the cell is faded with nothing closing")
    assertNull(closing.cutAt, "the cell is cut with nothing closing")
  }

  @Test
  fun aTapOnTheClosingPostsOwnCellTurnsItsCardRound() = closingUnderTheChrome {
    val closing = lowestCard()
    tap(onCell(OPENED_CELL))
    frames(1)
    assertEquals(0, landingCards())
    assertSame(closing, lowestCard())
    settleTheOpen()
    assertEquals(OPENED_CELL, shownIndex)
  }

  @Test
  fun aDragThatStartsUnderTheWholeCardNeitherOpensAPostNorScrolls() = underTheWholeClosingCard {
    val closing = lowestCard()
    dragWithinACell(Offset(0f, -DRAG_STEP))
    assertFalse(shown, "the drag opened post $shownIndex")
    framesUntil(SETTLE_FRAMES) { closing.landed }
    assertFalse(gridScrolled(), "the grid scrolled under the whole card")
  }

  @Test
  fun aSidewaysDragOverAShrinkingCardsGridOpensNoPost() = closingUnderTheChrome {
    dragWithinACell(Offset(DRAG_STEP, 0f))
    assertFalse(shown, "the drag opened post $shownIndex")
  }

  @Test
  fun aDragThatGoesSidewaysBeforeItGoesUpStillScrollsAShrinkingCardsGrid() = closingUnderTheChrome {
    val finger = press(onCell(ANOTHER_CELL))
    finger.scrollBy(Offset(touchSlop() + 1f, 0f))
    repeat(SCROLL_MOVES) { finger.scrollBy(Offset(0f, -SCROLL_STEP)) }
    finger.lift()
    frames(1)
    assertTrue(gridScrolled(), "the grid didn't scroll")
    assertFalse(shown, "the drag opened post $shownIndex")
  }

  private fun PhoneViewerScreen.dragWithinACell(step: Offset) {
    val finger = press(onCell(ANOTHER_CELL))
    check(step.getDistance() * DRAG_MOVES > touchSlop()) { "the finger stays within the touch slop" }
    repeat(DRAG_MOVES) { finger.scrollBy(step) }
    check(isOnCell(ANOTHER_CELL, finger.at)) { "the finger left its cell, which cancels the tap by itself" }
    finger.lift()
    frames(1)
  }

  private fun PhoneViewerScreen.scrollTheCellAway(): PhoneViewerScreen.Finger {
    val closing = lowestCard()
    val finger = press(onCell(ANOTHER_CELL))
    repeat(SCROLL_MOVES) {
      if (closing.cellInGrid) finger.scrollBy(Offset(0f, -FAST_SCROLL_STEP))
    }
    assertFalse(closing.cellInGrid, "the cell is still in the grid")
    assertFalse(closing.landed, "the card had landed before its cell left")
    return finger
  }

  private fun closingUnderTheChrome(gesture: PhoneViewerScreen.() -> Unit) = openUnderTheChrome {
    closeWithADragDown(FRAMES_INTO_THE_CLOSE)
    gesture()
  }

  private fun underTheWholeClosingCard(gesture: PhoneViewerScreen.() -> Unit) = openUnderTheChrome {
    dragDownOnThePicture()
    framesUntil(SETTLE_FRAMES) { stillClosing() }
    check(lowestCard().atFullSize) { "the card has started to shrink" }
    gesture()
  }

  private fun openUnderTheChrome(gesture: PhoneViewerScreen.() -> Unit) = phoneViewerTest {
    openFromGrid(OPENED_CELL, chromeAbove = 100.dp)
    withSetupMotion { openToPeek() }
    gesture()
  }

  private companion object {
    const val OPENED_CELL = 0
    const val CELL_BESIDE_IT = 1
    const val ANOTHER_CELL = 4
    const val FRAMES_INTO_THE_CLOSE = 4
    const val FRAMES_INTO_THE_FADE = 4
    const val FRAMES_TO_CUT_DOWN = 10
    const val SCROLL_MOVES = 16
    const val SCROLL_STEP = 12f
    const val FAST_SCROLL_STEP = 80f
    const val DRAG_MOVES = 3
    const val DRAG_STEP = 12f
    const val SETTLE_FRAMES = 90
  }
}
