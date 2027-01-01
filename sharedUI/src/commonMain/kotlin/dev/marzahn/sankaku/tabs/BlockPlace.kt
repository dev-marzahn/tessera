package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.ui.components.CountPillText
import dev.marzahn.sankaku.ui.components.NEXT
import dev.marzahn.sankaku.ui.components.PlaceText
import dev.marzahn.sankaku.ui.components.ShortSource

sealed interface BlockPlace {
  val source: String

  val short: ShortSource?

  val figures: String

  val text: PlaceText get() = PlaceText(source, figures)

  data class Kept(
    override val source: String,
    val position: Int,
    val count: Int,
    val kind: QueueKind,
    val decisions: KeptProgress,
    val closed: Boolean = false,
    override val short: ShortSource? = null,
  ) : BlockPlace {
    val last: Boolean get() = position == count

    override val figures: String get() = placeFigures(position, count)

    val spoken: String get() = "${if (kind == QueueKind.KeptBook) "kept book" else "kept post"} $figures"

    val closedSuffix: String get() = if (closed) ", closed" else ""
  }

  data class Head(override val source: String, val kept: Int, override val short: ShortSource? = null) : BlockPlace {
    override val figures: String get() = "$kept kept"

    val follow: String get() = "$figures ${if (kept == 1) "item follows" else "items follow"}"
  }
}

internal fun blockPlace(tabs: List<TabState>, index: Int, dropped: (TabId) -> Int = { 0 }): BlockPlace? =
  QueueIndex(tabs).placeAt(index, dropped)

internal fun keptBlockPlace(
  tab: TabState,
  source: TabState?,
  position: Int,
  count: Int,
  decisions: KeptProgress,
): BlockPlace.Kept? {
  val closed = tab.closedSource
  return when {
    source != null && headsKeptPosts(source.kind) ->
      BlockPlace.Kept(source.title, position, count, tab.kind, decisions, short = source.shortTitle)
    source == null && closed != null -> {
      val route = searchSource(closed)
      val short = shortTitle(route, tab.tagNames)
      BlockPlace.Kept(
        tabTitle(route, names = tab.tagNames),
        position,
        count,
        tab.kind,
        decisions,
        closed = true,
        short = short,
      )
    }
    else -> null
  }
}

internal fun blockEndLine(place: BlockPlace?, next: String?): String? {
  if (place !is BlockPlace.Kept || !place.last || next == null) return null
  return nextLine(next)
}

internal fun nextLine(next: String): String = NEXT + next

internal fun blockEndSpoken(place: BlockPlace?, next: String?): String =
  if (place is BlockPlace.Kept && place.last && next != null) ", last, next $next" else ""

internal fun leavingLabel(place: BlockPlace?): String? = place?.let { "Leaving ${it.source}" }

internal const val KEPT_PILL = "Kept"

internal fun pillText(
  place: BlockPlace?,
  position: Int,
  count: Int,
  feed: String?,
  card: UpNextCard.AtEnd?,
  next: String? = null,
  run: KeptRunKind? = null,
  tapHint: String = OPEN_QUEUE,
  nextSpoken: String = blockEndSpoken(place, next),
): CountPillText {
  if (card == UpNextCard.KeptEnd) {
    val kind = run ?: KeptRunKind.Kept
    return CountPillText(kind.pill, "end", "${kind.spoken}, end")
  }
  if (card != null) {
    return CountPillText("End", "$count", "Queue, end, after $count ${if (count == 1) "item" else "items"}")
  }
  val where = if (feed != null) {
    "after $position ${if (position == 1) "item" else "items"}"
  } else {
    "item $position of $count"
  }
  return when (place) {
    is BlockPlace.Kept -> keptPillText(
      place.source,
      place.figures,
      place.decisions,
      tapHint = tapHint,
      block = BlockPillDetails(place.closedSuffix, nextSpoken, place.short),
    )
    is BlockPlace.Head ->
      CountPillText(
        place.source,
        place.figures,
        "Queue, ${place.source}, ${place.follow}, $where$nextSpoken",
        short = place.short,
      )
    null -> if (feed != null) {
      CountPillText(null, feed, "Queue, $feed, $where$nextSpoken")
    } else {
      CountPillText(null, "$position / $count", "Queue, $where$nextSpoken")
    }
  }
}
