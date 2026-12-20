package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.ui.Tip
import dev.marzahn.sankaku.ui.components.CountPillText
import dev.marzahn.sankaku.ui.components.ShortSource

enum class KeptRunKind(val pill: String, val spoken: String, val endPane: String) {
  Kept(KEPT_PILL, "Kept posts", KEPT_END_PANE),
  Unseen("Unseen", "Unseen posts", UNSEEN_END_PANE),
  Later(Tip.LaterHint.text, "Later posts", LATER_END_PANE),
}

data class KeptProgress(val decided: Int, val total: Int) {
  val fraction: Float get() = if (total <= 0) 0f else (decided.toFloat() / total).coerceIn(0f, 1f)
}

data class RunProgress(val place: Int, val decisions: KeptProgress)

data class KeptTally(val kind: KeptRunKind, val goneThrough: Int, val dropped: List<String?>, val later: Int)

internal data class KeptRun(
  val kind: KeptRunKind,
  val ids: List<TabId>,
  val current: TabId,
  val decided: Set<TabId> = emptySet(),
  val dropped: Map<TabId, String?> = emptyMap(),
  val over: Boolean = false,
  val endCard: TabId? = null,
) {
  operator fun contains(id: TabId) = id in ids

  fun survivors(all: List<TabState>): Map<TabId, TabState> {
    val present = all.associateBy { it.id }
    return buildMap { for (id in ids) present[id]?.let { put(id, it) } }
  }

  fun landing(all: List<TabState>, from: TabId, forward: Boolean): TabState? {
    val left = survivors(all)
    val onCurrent = from == current
    if (!onCurrent) left[current]?.let { return it }
    val at = ids.indexOf(current)
    val next = neighbourOf(left, at, forward)
    if (current in left) return next
    return next ?: neighbourOf(left, at, !forward)
  }

  private fun neighbourOf(left: Map<TabId, TabState>, at: Int, forward: Boolean): TabState? {
    val indices = if (forward) at + 1..ids.lastIndex else at - 1 downTo 0
    return indices.firstNotNullOfOrNull { left[ids[it]] }
  }

  fun reopened(renamed: Map<TabId, TabId>, stillLater: (TabId) -> Boolean): KeptRun {
    val back = ids.any { it in renamed }
    return copy(
      ids = ids.map { renamed[it] ?: it },
      current = renamed[current] ?: current,
      endCard = endCard?.let { renamed[it] ?: it },
      decided = decided.mapNotNullTo(mutableSetOf()) { id ->
        renamed[id]?.takeIf(stillLater) ?: id.takeIf { it !in renamed }
      },
      dropped = dropped.filterKeys { it !in renamed },
      over = over && !back,
    )
  }
}

internal fun keptLeftByGOnly(tabs: List<TabState>, gOnly: Boolean, post: (TabState) -> TabPost?): List<TabState> =
  tabs.filter { it.kind.isKept && !(gOnly && isAdult(it, post(it))) }

internal fun laterPosts(tabs: List<TabState>, gOnly: Boolean, post: (TabState) -> TabPost?): List<TabState> =
  keptLeftByGOnly(tabs, gOnly, post).filter { it.later }

internal const val OPEN_QUEUE = "Open the queue"

internal class BlockPillDetails(
  val sourceSuffix: String,
  val figuresSuffix: String,
  val short: ShortSource?,
)

internal fun keptPillText(
  source: String,
  place: Int,
  total: Int,
  decisions: KeptProgress,
  tapHint: String = OPEN_QUEUE,
  block: BlockPillDetails? = null,
): CountPillText {
  val figures = "$place of $total"
  val sourceSuffix = block?.sourceSuffix.orEmpty()
  val figuresSuffix = block?.figuresSuffix.orEmpty()
  return CountPillText(
    source,
    figures,
    "$source$sourceSuffix, $figures$figuresSuffix. $tapHint",
    progress = decisions.fraction,
    short = block?.short,
  )
}

internal fun runPillText(kind: KeptRunKind, progress: RunProgress, tapHint: String = OPEN_QUEUE): CountPillText =
  keptPillText(kind.pill, progress.place, progress.decisions.total, progress.decisions, tapHint)

