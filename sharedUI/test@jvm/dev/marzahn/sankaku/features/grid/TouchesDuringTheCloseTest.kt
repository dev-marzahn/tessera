package dev.marzahn.sankaku.features.grid

import androidx.compose.ui.geometry.Offset
import org.junit.jupiter.api.Tag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Tag("heavy")
@Tag("viewer")
class TouchesDuringTheCloseTest {
  @Test
  fun aTapOnAnotherCellOpensItsPost() = closingOverTheGrid {
    tapToOpen(ANOTHER_CELL)
  }

  @Test
  fun aTapOnTheSameCellReopensItsPostAndADragDownClosesItAgain() = closingOverTheGrid {
    tapToOpen(OPENED_CELL)
    settleTheOpen()
    dragDownOnThePicture()
    framesUntil(SETTLE_FRAMES) { !shown }
    assertFalse(shown, "the drag down didn't close the reopened viewer")
  }

  @Test
  fun aTapOnTheOpenedCellsPlaceReopensItsPostFromTheFirstFrames() = phoneViewerTest {
    for (framesIn in EARLY_FRAMES) {
      openToPeekFrom(OPENED_CELL)
      closeWithADragDown(framesIn)
      tapToOpen(OPENED_CELL)
    }
  }

  @Test
  fun aTapOnAnEarlierCellUnderTheCardOpensThatCellsPostFromTheFirstFrames() = phoneViewerTest {
    for (framesIn in EARLY_FRAMES) {
      openToPeekFrom(LATE_CELL)
      closeWithADragDown(framesIn)
      tapToOpen(EARLIER_CELL_UNDER_THE_CARD)
    }
  }

  @Test
  fun aDragScrollsTheGrid() = closingOverTheGrid {
    assertEquals(0, firstVisibleCell())
    val finger = press(onCell(ANOTHER_CELL))
    repeat(SCROLL_MOVES) { finger.moveBy(Offset(0f, -SCROLL_STEP)) }
    assertTrue(stillClosing(), "the close had ended before the grid was checked")
    assertTrue(firstVisibleCell() > 0, "the drag didn't scroll the grid")
  }

  @Test
  fun aSwipeOnWhileAReopenedPostStillOpensLetsGoOfItsCell() = closingOverTheGrid {
    tapToOpen(OPENED_CELL)
    val finger = press(card().center)
    repeat(SWIPE_MOVES) { finger.moveBy(Offset(-SWIPE_STEP, 0f)) }
    finger.lift()
    framesUntil(SETTLE_FRAMES) { shownIndex != OPENED_CELL }
    frames(1)
    assertEquals(OPENED_CELL + 1, shownIndex, "the swipe didn't reach the next post")
    assertTrue(stillOpening(), "the open had settled before the swipe reached the next post")
    assertEquals(centreX() * 2, card().width, "the card still grows out of a cell")
  }

  private fun PhoneViewerScreen.tapToOpen(cell: Int) {
    tap(onCell(cell))
    frames(1)
    assertTrue(shown, "the tap didn't reach the grid")
    assertEquals(cell, shownIndex, "the tap opened another cell's post")
  }

  private fun closingOverTheGrid(gesture: PhoneViewerScreen.() -> Unit) = phoneViewerTest {
    openToPeekFrom(OPENED_CELL)
    closeWithADragDown()
    gesture()
  }

  private fun PhoneViewerScreen.openToPeekFrom(cell: Int) {
    openFromGrid(cell)
    withSetupMotion { openToPeek() }
  }

  private companion object {
    val EARLY_FRAMES = listOf(1, 4)
    const val LATE_CELL = 8
    const val EARLIER_CELL_UNDER_THE_CARD = 6
    const val OPENED_CELL = 0
    const val ANOTHER_CELL = 4
    const val SCROLL_MOVES = 10
    const val SCROLL_STEP = 40f
    const val SWIPE_MOVES = 6
    const val SWIPE_STEP = 50f
    const val SETTLE_FRAMES = 60
  }
}
