package dev.marzahn.sankaku.data

import io.kotest.property.Arb
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.withEdgecases
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GridSettingsTest {
  @Test
  fun aSizeSavedWithAnotherRangeIsSnappedToThisOne() {
    val file = InMemoryTextFile().apply { write("""{"cellWidth":400}""") }

    assertEquals(200, GridSettings(file, PostSizes.Phone).cellWidth.value)
  }

  @Test
  fun aHandEditedSizeIsSnappedAsItsRead() {
    val file = InMemoryTextFile().apply { write("""{"cellWidth":9999}""") }

    assertEquals(PostSizes.Desktop.max, GridSettings(file).cellWidth.value)
  }

  @Test
  fun anySizeSnapsToTheNearestStepWithinTheRange() = runTest {
    val sizes = Arb.element(PostSizes.Desktop, PostSizes.Phone)
    val widths = Arb.int(-1_000..10_000).withEdgecases(10, 80, 114, 160, 200, 400, 409, 411, 560, 9999, 10_000)
    checkAll(sizes, widths) { range, width ->
      val settings = GridSettings(InMemoryTextFile(), range)
      settings.setCellWidth(width)
      val snapped = settings.cellWidth.value!!
      assertTrue(snapped in range.min..range.max, "$width -> $snapped not in ${range.min}..${range.max}")
      assertEquals(0, (snapped - range.min) % range.step, "$width -> $snapped not on step ${range.step}")
      val clamped = width.coerceIn(range.min, range.max)
      assertTrue(abs(snapped - clamped) <= range.step / 2, "$width -> $snapped not nearest step to $clamped")
    }
  }

  @Test
  fun outOfRangeSizesClampToTheBounds() = runTest {
    val sizes = Arb.element(PostSizes.Desktop, PostSizes.Phone)
    checkAll(sizes, Arb.int(-1_000..0).withEdgecases(-1_000, -70, 0)) { range, delta ->
      val settings = GridSettings(InMemoryTextFile(), range)
      settings.setCellWidth(range.min + delta)
      assertEquals(range.min, settings.cellWidth.value)
    }
    checkAll(sizes, Arb.int(0..10_000).withEdgecases(0, 200, 10_000)) { range, delta ->
      val settings = GridSettings(InMemoryTextFile(), range)
      settings.setCellWidth(range.max + delta)
      assertEquals(range.max, settings.cellWidth.value)
    }
  }
}
