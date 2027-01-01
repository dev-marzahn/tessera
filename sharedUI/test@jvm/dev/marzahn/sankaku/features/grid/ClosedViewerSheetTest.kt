package dev.marzahn.sankaku.features.grid

import androidx.compose.animation.core.snap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import dev.marzahn.sankaku.testing.CompositionWithoutUi
import dev.marzahn.sankaku.testing.runCompositionWithoutUi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame

class ClosedViewerSheetTest {
  private val stops = SheetStops(half = 800f, full = 1600f)
  private var item by mutableStateOf<String?>("first")
  private var viewerOn by mutableStateOf<String?>("1")
  private lateinit var sheet: ViewerSheetState

  @Composable
  private fun Queue() {
    val items = rememberSaveableStateHolder()
    item?.let { shown -> items.SaveableStateProvider(shown) { viewerOn?.let { Viewer(it) } } }
  }

  @Composable
  private fun Viewer(postId: String) {
    val scope = rememberCoroutineScope()
    sheet = rememberViewerSheetState(scope, snap(), flingThreshold = 1200f, isClosing = { false }, postId = postId)
  }

  private fun CompositionWithoutUi.raiseTheSheet(to: SheetStop = SheetStop.Full) {
    setContent { Queue() }
    change { sheet.update(stops) }
    change { sheet.animateTo(stops.at(to)) }
    assertEquals(to, sheet.stop)
  }

  private fun assertTheSheetComesBackAt(stop: SheetStop) = runCompositionWithoutUi {
    raiseTheSheet(to = stop)
    val left = sheet

    change { item = null }
    change { item = "first" }

    assertNotSame(left, sheet)
    assertEquals(stop, sheet.stop)
    assertFalse(sheet.atPeek)
    sheet.update(stops)
    assertEquals(stops.at(stop), sheet.lift)
  }

  @Test
  fun aSheetLeftAtHalfIsAtHalfBeforeTheWindowIsMeasured() = assertTheSheetComesBackAt(SheetStop.Half)

  @Test
  fun aSheetLeftAtFullIsAtFullBeforeTheWindowIsMeasured() = assertTheSheetComesBackAt(SheetStop.Full)

  private fun CompositionWithoutUi.assertTheNextViewerStartsAtPeek() {
    change { sheet.update(stops) }
    assertEquals(SheetStop.Peek, sheet.stop)
    assertEquals(0f, sheet.lift)
  }

  @Test
  fun aViewerOpenedAgainOnTheSameItemStartsAtPeek() = runCompositionWithoutUi {
    raiseTheSheet()

    change { viewerOn = null }
    change { viewerOn = "1" }

    assertTheNextViewerStartsAtPeek()
  }

  @Test
  fun aStopWhoseViewerDidntComeBackDoesntReachAnotherPost() = runCompositionWithoutUi {
    raiseTheSheet()

    change { item = null }
    change {
      viewerOn = null
      item = "first"
    }
    change { viewerOn = "2" }

    assertTheNextViewerStartsAtPeek()
  }

  @Test
  fun anotherItemsViewerStartsAtPeek() = runCompositionWithoutUi {
    raiseTheSheet()

    change { item = "second" }

    assertTheNextViewerStartsAtPeek()
  }
}
