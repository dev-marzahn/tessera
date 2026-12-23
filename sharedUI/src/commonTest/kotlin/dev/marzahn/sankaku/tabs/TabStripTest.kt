package dev.marzahn.sankaku.tabs

import androidx.compose.ui.unit.Density
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TabStripTest {
  private fun strip(ids: List<Int>, blockStarts: Set<Int> = emptySet()) =
    Density(1f).fitStrip(
      ids.map { StripTab(TabId("$it"), startsBlock = it in blockStarts) },
      available = 1_100,
      countSlot = 50,
    )

  @Test
  fun aTabCutByAFewPixelsAtTheEdgeStillCountsAsShown() {
    assertFalse(mostlyHidden(0..99, scrolled = 4, viewport = 300))
    assertFalse(mostlyHidden(204..303, scrolled = 0, viewport = 300))
  }

  @Test
  fun aTabMostlyOrFullyOutOfViewCounts() {
    assertTrue(mostlyHidden(0..99, scrolled = 60, viewport = 300))
    assertTrue(mostlyHidden(400..499, scrolled = 0, viewport = 300))
  }

  @Test
  fun theHiddenCountsAgreeWithEveryTabsPlaceWhereverTheStripIsScrolled() {
    val count = 1_300
    val strip = strip((0 until count).toList(), blockStarts = (0 until count step 7).toSet())
    val spans = strip.starts.map { it until it + strip.tabWidth }

    (0..strip.maxScroll step 97).plus(strip.maxScroll).forEach { scrolled ->
      val hidden = spans.filter { mostlyHidden(it, scrolled, strip.viewport) }
      val before = hidden.count { it.first < scrolled }
      assertEquals(HiddenCounts(before, hidden.size - before), strip.hiddenCounts(scrolled), "scrolled to $scrolled")
    }
  }

  @Test
  fun onlyABlockThatIsNotFirstStandsApart() {
    val plain = strip((0..9).toList())
    val inBlocks = strip((0..9).toList(), blockStarts = setOf(0, 2))
    assertEquals(plain.starts.first(), inBlocks.starts.first())

    val gaps = inBlocks.starts.zipWithNext { start, next -> next - start - inBlocks.tabWidth }
    val gapBeforeTheBlock = gaps[1]
    val otherGaps = gaps.filterIndexed { index, _ -> index != 1 }
    assertEquals(1, otherGaps.distinct().size, "the gaps are $gaps")
    assertTrue(gapBeforeTheBlock > otherGaps.first(), "the gaps are $gaps")
  }

  @Test
  fun aTabInsertedBeforeTheFirstOneInViewMovesNothingWhenTheViewStartsInAGap() {
    val before = strip((0..99).toList())
    val scrolled = before.starts[50] - 1
    val after = strip((0..49) + 100 + (50..99))

    val moved = after.keepingInPlace(before, scrolled)

    assertEquals(before.starts[50] - scrolled, after.starts[51] - moved)
  }

  @Test
  fun closingTheFirstTabInViewKeepsTheOthersInPlace() {
    val before = strip((0..99).toList())
    val scrolled = before.starts[50] + 30
    val after = strip((0..99) - (0..9).toSet() - 50)

    val moved = after.keepingInPlace(before, scrolled)

    assertEquals(before.starts[51] - scrolled, after.starts[40] - moved)
  }

  @Test
  fun twinsInARowAreNumberedByTheirPlaceInTheRun() {
    assertEquals(
      listOf("", " · 2", " · 3", "", "", "", " · 2"),
      twinSuffixes(listOf("Xingtong", "Xingtong", "Xingtong", "Rosehip", "Xingtong", "Rosehip", "Rosehip")),
    )
    assertEquals(emptyList(), twinSuffixes(emptyList()))
  }
}
