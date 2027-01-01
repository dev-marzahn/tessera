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

data class RunProgress(val place: Int, val decisions: KeptProgress) {
  val figures: String get() = placeFigures(place, decisions.total)
}

internal fun placeFigures(place: Int, count: Int): String = "$place of $count"

data class KeptTally(val kind: KeptRunKind, val goneThrough: Int, val dropped: List<String?>, val later: Int)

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
  figures: String,
  decisions: KeptProgress,
  tapHint: String = OPEN_QUEUE,
  block: BlockPillDetails? = null,
): CountPillText {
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

internal fun runPillText(
  kind: KeptRunKind,
  progress: RunProgress,
  tapHint: String = OPEN_QUEUE,
  nextSpoken: String = "",
): CountPillText = keptPillText(
  kind.pill,
  progress.figures,
  progress.decisions,
  tapHint,
  BlockPillDetails(sourceSuffix = "", figuresSuffix = nextSpoken, short = null),
)

