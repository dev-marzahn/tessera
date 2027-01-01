package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route

internal fun blockStart(all: List<TabState>, index: Int): Int {
  val head = all[index].head
  var start = index
  while (start > 0 && all[start].block == head && all[start - 1].head == head) start--
  return start
}

internal fun blockEnd(all: List<TabState>, index: Int): Int {
  val head = all[index].head
  var end = index
  while (end < all.lastIndex && all[end + 1].block == head) end++
  return end
}

internal fun blockFrom(all: List<TabState>, index: Int): List<TabState> =
  all.subList(index, blockEnd(all, index) + 1).toList()

internal fun blockUnder(source: TabState, route: Route?): TabId? = source.id.takeIf { feedOf(route) == null }

internal fun TabState.joinBlockOf(source: TabState) {
  block = blockUnder(source, top)
  closedSource = null
}
