package dev.marzahn.sankaku.features.grid

import io.kotest.property.Arb
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.withEdgecases
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertTrue

class GridColumnsTest {
  @Test
  fun columnsAreTheMostCellsThatFitAndAlwaysAtLeastOne() = runTest {
    val widths = Arb.int(0..4000).withEdgecases(0, 50, 423, 424, 1044, 1904)
    val minCells = Arb.int(1..1000).withEdgecases(100, 220, 240, 330, 360, 460, 600)
    val gaps = Arb.int(0..40).withEdgecases(0, 8, 12)
    checkAll(widths, minCells, gaps) { width, minCell, gap ->
      val columns = gridColumns(width, minCell, gap)
      assertTrue(columns >= 1, "at least one column for ($width, $minCell, $gap)")
      if (columns > 1) {
        assertTrue(columns.toLong() * minCell + (columns - 1L) * gap <= width, "$columns don't fit in $width")
      }
      assertTrue((columns + 1L) * minCell + columns.toLong() * gap > width, "another column fit in $width")
    }
  }
}
