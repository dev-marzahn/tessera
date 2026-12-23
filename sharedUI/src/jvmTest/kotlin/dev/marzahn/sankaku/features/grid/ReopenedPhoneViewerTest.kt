package dev.marzahn.sankaku.features.grid

import androidx.compose.ui.geometry.Offset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Tag

@Tag("ui")
@Tag("viewer")
class ReopenedPhoneViewerTest {
  @Test
  fun aDragDownOnThePictureClosesIt() = reopenedMidClose {
    settleTheOpen()
    dragDownOnThePicture()
    framesUntil(SETTLE_FRAMES) { !shown }
    assertFalse(shown, "the drag down didn't close the viewer")
  }

  @Test
  fun aDragUpOnTheFlyingBarRaisesItsSheet() = reopenedMidClose {
    frames(1)
    assertTrue(stillOpening(), "the open had settled before the drag")
    assertADragUpOnTheBarRaisesTheSheet()
  }

  @Test
  fun aDragUpOnTheDockedBarRaisesItsSheet() = reopenedMidClose {
    settleTheOpen()
    assertADragUpOnTheBarRaisesTheSheet()
  }

  @Test
  fun tapsBelowThePictureHideItsControlsAndBringThemBack() = reopenedMidClose {
    settleTheOpen()
    assertTapsHideTheControlsAndBringThemBack(Offset(BESIDE_THE_PILL, pillCentreY()))
  }

  @Test
  fun tapsOnThePictureHideItsControlsAndBringThemBack() = reopenedMidClose {
    settleTheOpen()
    assertTapsHideTheControlsAndBringThemBack(pictureAboveTheSheet())
  }

  private fun reopenedMidClose(gesture: PhoneViewerScreen.() -> Unit) = phoneViewerTest {
    showViewer(ViewerPosts.unzoomablePicture)
    openToPeek()
    dragDownOnThePicture()
    framesUntil(SETTLE_FRAMES) { !shown }
    frames(FRAMES_INTO_THE_CLOSE)
    openAgainMidClose()
    gesture()
  }

  private fun PhoneViewerScreen.assertADragUpOnTheBarRaisesTheSheet() {
    val finger = press(bar().center)
    val lifts = List(DRAG_MOVES) { finger.moveBy(Offset(0f, -DRAG_STEP)).lift }
    finger.lift()
    assertTrue(lifts.last() > 0f, "the sheet didn't follow the drag")
    untilTheSheetRests()
    assertEquals(shownStops().half, sheetLift(), 1f, "the sheet didn't settle at half")
  }

  private fun PhoneViewerScreen.assertTapsHideTheControlsAndBringThemBack(at: Offset) {
    tap(at)
    framesUntil(SETTLE_FRAMES) { positionPillTop() < 0f }
    assertTrue(positionPillTop() < 0f, "the tap didn't hide the controls")
    frames(SETTLE_FRAMES)
    tap(at)
    framesUntil(SETTLE_FRAMES) { positionPillTop() >= 0f }
    assertTrue(positionPillTop() >= 0f, "the second tap didn't bring the controls back")
  }

  private fun PhoneViewerScreen.dragDownOnThePicture() {
    val finger = press(pictureAboveTheSheet())
    repeat(DRAG_MOVES) { finger.moveBy(Offset(0f, DRAG_STEP)) }
    finger.lift()
  }

  private companion object {
    const val FRAMES_INTO_THE_CLOSE = 12
    const val DRAG_MOVES = 20
    const val DRAG_STEP = 16f
    const val SETTLE_FRAMES = 60
    const val BESIDE_THE_PILL = 20f
  }
}
