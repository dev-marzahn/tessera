package dev.marzahn.sankaku.tabs

internal class LaterOpens {
  class WayOut(val opener: TabState, val to: TabState)

  private val openers = mutableMapOf<TabId, TabId>()

  fun opened(head: TabId, from: TabId) {
    openers[head] = from
  }

  fun runEnd(all: List<TabState>, index: Int): Int {
    val opener = all[index].head
    var end = blockEnd(all, index)
    while (end < all.lastIndex && isFrom(all[end + 1].head, opener)) end = blockEnd(all, end + 1)
    return end
  }

  fun wayOut(all: List<TabState>, end: Int, wayBackOf: (TabId) -> TabState?): WayOut? {
    for (opener in generateSequence(all[end].head) { openers[it] }) {
      val start = startOf(all, opener, end) ?: continue
      val runEnd = runEnd(all, start).takeIf { it >= end } ?: continue
      val wayBack = wayBackOf(opener) ?: continue
      return WayOut(all[start], wayBack).takeIf { runEnd == end }
    }
    return null
  }

  private fun startOf(all: List<TabState>, opener: TabId, end: Int): Int? {
    val found = all.indexOfFirst { it.id == opener }.takeIf { it in 0..end }
    return found ?: end.takeIf { opener == all[end].head }
  }

  fun rebuild(all: List<TabState>, openerOf: (FoundOn) -> TabState?) {
    all.forEachIndexed { index, tab ->
      if (tab.head != tab.id) return@forEachIndexed
      val opener = tab.foundOn?.let(openerOf) ?: return@forEachIndexed
      val start = all.indexOf(opener)
      if (start in 0 until index && runEnd(all, start) + 1 == index) openers[tab.id] = opener.id
    }
  }

  fun renamed(renamed: Map<TabId, TabId>) {
    val kept = openers.entries.associate { (head, from) -> (renamed[head] ?: head) to (renamed[from] ?: from) }
    openers.clear()
    openers.putAll(kept)
  }

  fun forgetAllBut(alive: Set<TabId>) {
    openers.entries.retainAll { (head, from) -> head in alive && from in alive }
  }

  private fun isFrom(head: TabId, opener: TabId): Boolean =
    generateSequence(openers[head]) { openers[it] }.any { it == opener }
}
