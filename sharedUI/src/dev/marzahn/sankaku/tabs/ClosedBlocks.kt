package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route

internal class TakenBack(val at: Int, val posts: List<TabState>, val from: TabId?) {
  fun holds(id: TabId): Boolean = posts.any { it.id == id }
}

internal fun closedHeadSearch(tab: TabState): HeadSearch? = tab.closedSource?.let { headSearch(searchSource(it)) }

internal fun closedBlockIn(all: List<TabState>, route: Route?): List<TabState> {
  val search = headSearch(route) ?: return emptyList()
  val first = all.indexOfFirst { closedHeadSearch(it) == search }
  return if (first < 0) emptyList() else blockFrom(all, first)
}

internal fun closedBlockFor(all: List<TabState>, route: Route?): TakenBack? {
  val back = closedBlockIn(all, route)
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
