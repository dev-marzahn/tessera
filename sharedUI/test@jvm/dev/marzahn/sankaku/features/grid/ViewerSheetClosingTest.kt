package dev.marzahn.sankaku.features.grid

import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import dev.marzahn.sankaku.testing.CompositionWithoutUi
import dev.marzahn.sankaku.testing.runCompositionWithoutUi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag

@Tag("viewer")
class ViewerSheetClosingTest {
  private val viewer = ViewerOnScreen(overTouchGrid = true) { true }
  private val card = viewer.current
  private var opening by mutableIntStateOf(1)
  private var going by mutableStateOf(false)
  private var chromeHidden = false
  private lateinit var sheet: ViewerSheetState
  private lateinit var dismiss: CardDismiss

  @Composable
  private fun OpenPost() {
    val movement = rememberViewerMovement(card, ViewerOpening.Overlay(opening), POST, tween(100)) { going }
    dismiss = movement.dismiss
    sheet = movement.sheet
    LaunchedEffect(sheet) { sheet.update(SheetStops(half = HALF, full = FULL)) }
  }

  private fun dragThePicture(dy: Float, velocity: Float = 0f) {
    val drag = PictureDrag(
      SheetDrag(sheet, onMoved = {}),
      dismiss,
      closes = { by, fromSeekRow ->
        dragDownCloses(by, sheet.headedForPeek, zoomed = false, ViewerMode.Overlay, closable = true, fromSeekRow)
      },
      onSeekRow = { false },
      onLifting = { chromeHidden = false },
      letGo = { if (dismiss.offset >= CLOSING_DRAG) card.leave() else dismiss.springBack() },
    )
    drag.start(Offset.Zero)
    drag.dragBy(dy)
    drag.stop(velocity)
  }

  private fun tapThePostAgain() {
    viewer.open(POST, closing = ShownPost(POST, index = 0, opening))
    opening++
  }

  private fun CompositionWithoutUi.closeAtHalf() {
    setContent { OpenPost() }
    change {
      sheet.dragBy(-HALF)
      card.leave()
    }
  }

  @Test
  fun aFlickUpBeforeTheClosesFirstFrameDoesNotLiftTheSheet() = runCompositionWithoutUi {
    setContent { OpenPost() }
    change {
      dragThePicture(CLOSING_DRAG)
      dragThePicture(-FULL, velocity = -5000f)
      assertEquals(0f, sheet.lift, "the flick squeezed the closing picture")
    }
    assertEquals(0f, sheet.lift)
    assertEquals(CLOSING_DRAG, dismiss.offset, "the flick moved the closing card")
  }

  @Test
  fun aFlickUpAsTheViewerGoesDoesNotLiftTheSheet() = runCompositionWithoutUi {
    setContent { OpenPost() }
    change {
      going = true
      dragThePicture(-FULL, velocity = -5000f)
      assertEquals(0f, sheet.lift)
    }
  }

  @Test
  fun aFlickUpDuringACloseLeavesHiddenChromeHidden() = runCompositionWithoutUi {
    setContent { OpenPost() }
    change {
      chromeHidden = true
      dragThePicture(CLOSING_DRAG)
      dragThePicture(-FULL, velocity = -5000f)
      assertTrue(chromeHidden, "the chrome came back and took room from the closing picture")
    }
  }

  @Test
  fun aDragUpOnAnOpenPostBringsHiddenChromeBack() = runCompositionWithoutUi {
    setContent { OpenPost() }
    change {
      chromeHidden = true
      dragThePicture(-100f)
      assertFalse(chromeHidden)
    }
  }

  @Test
  fun aDragDownBeforeTheClosesFirstFrameDoesNotPullTheCardFurther() = runCompositionWithoutUi {
    setContent { OpenPost() }
    change {
      dragThePicture(CLOSING_DRAG)
      dragThePicture(100f)
      assertEquals(CLOSING_DRAG, dismiss.offset)
    }
  }

  @Test
  fun aDragUpOnAnOpenPostLiftsTheSheetByItsDistance() = runCompositionWithoutUi {
    setContent { OpenPost() }
    change {
      dragThePicture(-100f)
      assertEquals(100f, sheet.lift)
    }
  }

  @Test
  fun aPostTappedAgainBeforeTheClosesFirstFrameLiftsItsSheet() = runCompositionWithoutUi {
    setContent { OpenPost() }
    change {
      dragThePicture(CLOSING_DRAG)
      tapThePostAgain()
    }
    change {
      dragThePicture(-100f)
      assertEquals(100f, sheet.lift)
    }
  }

  @Test
  fun aPostTappedAgainLaterInItsCloseLiftsItsSheet() = runCompositionWithoutUi {
    setContent { OpenPost() }
    change { dragThePicture(CLOSING_DRAG) }
    change { tapThePostAgain() }
    change {
      dragThePicture(-100f)
      assertEquals(100f, sheet.lift)
    }
  }

  @Test
  fun aDragDownTooShortToCloseSpringsBackAndTheSheetStillLifts() = runCompositionWithoutUi {
    setContent { OpenPost() }
    change {
      dragThePicture(CLOSING_DRAG / 2)
      assertEquals(CLOSING_DRAG / 2, dismiss.offset)
    }
    assertEquals(0f, dismiss.offset)
    change {
      dragThePicture(-100f)
      assertEquals(100f, sheet.lift)
    }
  }

  @Test
  fun aDragDoesNotMoveAClosingSheet() = runCompositionWithoutUi {
    closeAtHalf()
    assertEquals(0f, sheet.dragBy(-100f))
    assertEquals(0f, sheet.dragBy(100f))
    assertEquals(HALF, sheet.lift)
  }

  @Test
  fun nestedScrollDoesNotMoveAClosingSheetAndKeepsTheDetailsStill() = runCompositionWithoutUi {
    closeAtHalf()
    val up = Offset(0f, -100f)
    val down = Offset(0f, 100f)
    val fling = Velocity(0f, -5000f)
    change {
      for (touched in listOf(true, false)) {
        sheet.touched = touched
        assertEquals(up, sheet.connection.onPreScroll(up, NestedScrollSource.UserInput))
        assertEquals(Offset.Zero, sheet.connection.onPostScroll(Offset.Zero, down, NestedScrollSource.UserInput))
        assertEquals(fling, runBlocking { sheet.connection.onPreFling(fling) })
      }
    }
    assertEquals(HALF, sheet.lift)
  }

  @Test
  fun noStepOrSpringMovesAClosingSheet() = runCompositionWithoutUi {
    closeAtHalf()
    change {
      assertFalse(sheet.scrollBy(100f))
      assertFalse(sheet.scrollBy(-100f))
      assertFalse(sheet.expand())
      assertFalse(sheet.collapse())
      assertFalse(sheet.animateTo(0f))
      sheet.step()
      sheet.settle(-5000f)
    }
    assertEquals(HALF, sheet.lift)
  }

  @Test
  fun aSheetLeftBetweenStopsSettlesToOneWhenClosingStarts() = runCompositionWithoutUi {
    setContent { OpenPost() }
    change {
      sheet.dragBy(-(HALF + 40f))
      card.leave()
      sheet.settle(-5000f)
    }
    assertEquals(HALF, sheet.lift)
  }

  private companion object {
    const val POST = "post"
    const val HALF = 300f
    const val FULL = 600f
    const val CLOSING_DRAG = 400f
  }
}
