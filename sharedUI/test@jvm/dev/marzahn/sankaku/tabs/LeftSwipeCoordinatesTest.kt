package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.marzahn.sankaku.testing.PlacedLayout
import dev.marzahn.sankaku.testing.runCompositionWithoutUi
import kotlin.test.Test
import kotlin.test.assertNull

class LeftSwipeCoordinatesTest {
  @Test
  fun aSwipeAreaThatLeftHoldsNoCoordinates() = runCompositionWithoutUi {
    var shown by mutableStateOf(true)
    lateinit var slot: CoordinatesSlot
    setContent { if (shown) slot = rememberCoordinatesSlot() }
    slot.coordinates = PlacedLayout

    change { shown = false }

    assertNull(slot.coordinates)
  }
}
