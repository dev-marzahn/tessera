package dev.marzahn.sankaku.features.grid

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.marzahn.sankaku.testing.PlacedLayout
import dev.marzahn.sankaku.testing.runCompositionWithoutUi
import kotlin.test.Test
import kotlin.test.assertEquals

class ClosedViewerCoordinatesTest {
  @Test
  fun aClosedViewerHoldsNoCoordinates() = runCompositionWithoutUi {
    var shown by mutableStateOf(true)
    lateinit var coordinates: ViewerCoordinates
    setContent { if (shown) coordinates = remember { ViewerCoordinates() } }
    with(coordinates) {
      viewer = PlacedLayout
      bar = PlacedLayout
      sheet = PlacedLayout
      seekRow = PlacedLayout
      image = PlacedLayout
      seekTrack = PlacedLayout
    }

    change { shown = false }

    val held = with(coordinates) { listOfNotNull(viewer, bar, sheet, seekRow, image, seekTrack) }
    assertEquals(emptyList(), held)
  }
}
