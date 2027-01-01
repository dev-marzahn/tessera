package dev.marzahn.sankaku.tabs

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.floor

internal val TabMinWidth = 120.dp

internal val TabMaxWidth = 240.dp

internal val TabGap = 4.dp

private val StripStartGap = 8.dp

private val BlockGap = 6.dp

private const val TABS_BESIDE_THE_VIEW = 2

internal class StripTab(val id: TabId, val startsBlock: Boolean)

internal data class HiddenCounts(val before: Int, val after: Int)

internal class StripGaps(val start: Int, val tab: Int, val block: Int)

internal class TabStripLayout(
  private val tabs: List<StripTab>,
  private val gaps: StripGaps,
  val tabWidth: Int,
  private val viewStart: Int,
  val viewport: Int,
) {
  val starts: List<Int> = buildList(tabs.size) {
    var start = gaps.start
    tabs.forEachIndexed { index, tab ->
      if (index > 0 && tab.startsBlock) start += gaps.block
      add(start)
      start += tabWidth + gaps.tab
    }
  }

  val width: Int = starts.lastOrNull()?.let { it + tabWidth } ?: 0

  val maxScroll: Int = (width - viewport).coerceAtLeast(0)

  val overflows: Boolean = viewport in 1..<width

  operator fun contains(id: TabId): Boolean = indexOf(id) >= 0

  fun idAt(index: Int): TabId = tabs[index].id

  fun hiddenCounts(scrolled: Int): HiddenCounts {
    val shown = inView(scrolled).filterNot { mostlyHidden(spanOf(it), scrolled, viewport) }
    val before = shown.firstOrNull() ?: (lastStartingBy(scrolled) + 1)
    return HiddenCounts(before, after = tabs.size - before - shown.size)
  }

  fun composed(scrolled: Int, focusable: Set<TabId>): List<Int> {
    val inView = inView(scrolled)
    val besideView = inView.first - TABS_BESIDE_THE_VIEW..inView.last + TABS_BESIDE_THE_VIEW
    val besideFocusable = focusable.map(::indexOf).filter { it >= 0 }.flatMap { it - 1..it + 1 }
    return (besideView + besideFocusable).filter { it in tabs.indices }.distinct().sorted()
  }

  fun revealing(id: TabId, scrolled: Int): Int {
    val index = indexOf(id)
    if (index < 0 || viewport <= 0) return scrolled
    val span = spanOf(index)
    return minOf(span.first - gaps.start, maxOf(scrolled, span.last + 1 - viewport)).coerceIn(0, maxScroll)
  }

  fun showsWhole(id: TabId, scrolled: Int): Boolean = id in this && revealing(id, scrolled) == scrolled

  fun keepingInPlace(previous: TabStripLayout, scrolled: Int): Int {
    val inView = if (previous.overflows) previous.inView(scrolled) else IntRange.EMPTY
    val kept = inView.firstOrNull { previous.tabs[it].id in this } ?: return scrolled
    val shift = viewStart + starts[indexOf(previous.tabs[kept].id)] - previous.viewStart - previous.starts[kept]
    return scrolled + shift
  }

  private fun indexOf(id: TabId): Int = tabs.indexOfFirst { it.id == id }

  private fun spanOf(index: Int): IntRange = starts[index] until starts[index] + tabWidth

  private fun inView(scrolled: Int): IntRange {
    val lastEndingBefore = lastStartingBy(scrolled - tabWidth)
    return lastEndingBefore + 1..lastStartingBy(scrolled + viewport - 1)
  }

  private fun lastStartingBy(x: Int): Int = starts.binarySearch(x).let { if (it >= 0) it else -it - 2 }

  companion object {
    val Empty =
      TabStripLayout(emptyList(), StripGaps(start = 0, tab = 0, block = 0), tabWidth = 0, viewStart = 0, viewport = 0)
  }
}

internal fun Density.fitStrip(tabs: List<StripTab>, available: Int, countSlot: Int): TabStripLayout {
  fun laidOut(tabWidth: Dp, viewStart: Int, viewport: Int) = TabStripLayout(
    tabs = tabs,
    gaps = StripGaps(StripStartGap.roundToPx(), TabGap.roundToPx(), BlockGap.roundToPx()),
    tabWidth = tabWidth.roundToPx(),
    viewStart = viewStart,
    viewport = viewport,
  )
  val shared = sharedTabWidth(available.toDp(), tabs.size, blockGaps = tabs.drop(1).count { it.startsBlock })
  val whole = laidOut(shared, viewStart = 0, viewport = available)
  if (!whole.overflows) return whole
  val viewport = (available - 2 * countSlot).coerceAtLeast(0)
  val widestInView = (viewport.toDp() - StripStartGap).coerceAtLeast(TabMinWidth)
  return laidOut(minOf(shared, widestInView), viewStart = countSlot, viewport)
}

internal fun mostlyHidden(span: IntRange, scrolled: Int, viewport: Int): Boolean {
  val shown = minOf(span.last + 1, scrolled + viewport) - maxOf(span.first, scrolled)
  return shown * 2 < span.last + 1 - span.first
}

internal fun sharedTabWidth(available: Dp, count: Int, blockGaps: Int): Dp {
  if (count <= 0 || available <= 0.dp) return TabMaxWidth
  val room = available - StripStartGap - TabGap * (count - 1) - BlockGap * blockGaps
  val share = floor((room / count).value).dp
  return if (share < TabMinWidth) TabMaxWidth else share.coerceAtMost(TabMaxWidth)
}
