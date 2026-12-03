package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.queue.QueueKind

internal class TakenBack(val at: Int, val posts: List<TabState>, val from: TabId?) {
  fun holds(id: TabId): Boolean = posts.any { it.id == id }
}

internal fun closedBlockIn(all: List<TabState>, route: Route?): List<TabState> {
  if (route == null || sourceSearch(route) == null) return emptyList()
  val first = all.indexOfFirst { tab -> tab.closedSource?.let { takesBack(route, it) } == true }
  return if (first < 0) emptyList() else all.subList(first, blockEnd(all, first) + 1).toList()
}

internal fun closedBlockFor(all: List<TabState>, tab: TabState): TakenBack? {
  val back = closedBlockIn(all, tab.top)
  val first = back.firstOrNull() ?: return null
  return TakenBack(all.indexOf(first), back, first.block)
}

internal fun placedWith(
  all: List<TabState>,
  tab: TabState,
  taken: TakenBack?,
  at: (rest: List<TabState>) -> Int,
): List<TabState> {
  val posts = taken?.posts.orEmpty()
  val rest = all - posts.toSet()
  return rest.toMutableList().apply { addAll(at(rest).coerceIn(0, size), listOf(tab) + posts) }
}

private fun takesBack(route: Route, search: List<String>): Boolean {
  val closed = searchSource(search)
  val kind = queueKind(route)
  if (kind != queueKind(closed)) return false
  return when (kind) {
    QueueKind.Source -> sourceKeyOf(route)?.let { it == sourceKeyOf(closed) } == true
    QueueKind.Feed -> QueueKind.feedOf((route as Route.Grid).tags) == QueueKind.feedOf(search)
    else -> false
  }
}
