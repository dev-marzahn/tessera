package dev.marzahn.sankaku.features.grid

import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.boolean
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class BarSpotTakerTest {
  @Test
  fun barSpotTakerMatchesItsTruthTable() = runTest {
    val table = mapOf(
      Triple(false, false, false) to BarSpotTaker.Bar,
      Triple(false, false, true) to BarSpotTaker.Bar,
      Triple(false, true, false) to BarSpotTaker.Stats,
      Triple(false, true, true) to BarSpotTaker.Bar,
      Triple(true, false, false) to BarSpotTaker.Nobody,
      Triple(true, false, true) to BarSpotTaker.Nobody,
      Triple(true, true, false) to BarSpotTaker.Nobody,
      Triple(true, true, true) to BarSpotTaker.Nobody,
    )
    checkAll(Exhaustive.boolean(), Exhaustive.boolean(), Exhaustive.boolean()) { closing, barDocked, barDragging ->
      assertEquals(
        table.getValue(Triple(closing, barDocked, barDragging)),
        barSpotTaker(closing, barDocked, barDragging),
      )
    }
  }
}
