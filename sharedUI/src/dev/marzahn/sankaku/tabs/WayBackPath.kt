package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.mutableStateMapOf

internal class WayBackPath(
  private val laterOpens: LaterOpens,
) {
  private val returns = mutableStateMapOf<TabId, TabId>()

  operator fun get(head: TabId): TabId? = returns[head]

  fun returnFor(all: List<TabState>, head: TabId): TabState? =
    returns[head]?.let { id -> all.firstOrNull { it.id == id } }?.takeIf { it.head != head }

  fun record(head: TabId, to: TabId) {
    returns[head] = to
  }

  fun forget(head: TabId) {
    returns.remove(head)
  }

  fun reached(id: TabId) {
    returns.entries.filter { it.value == id }.forEach { returns.remove(it.key) }
  }

  fun clear() {
    returns.clear()
  }

  fun renamed(renamed: Map<TabId, TabId>) {
    val kept = returns.entries.associate { (head, tab) -> (renamed[head] ?: head) to (renamed[tab] ?: tab) }
    returns.clear()
    returns.putAll(kept)
  }

  fun wayOut(all: List<TabState>, end: Int, targets: List<TabState>): LaterOpens.WayOut? =
    laterOpens.wayOut(all, end) { returnFor(targets, it) }

  private fun wayBack(all: List<TabState>, id: TabId): TabState? {
    val index = all.indexOfFirst { it.id == id }
    if (index < 0) return null
    val end = laterOpens.runEnd(all, index)
    return wayOut(all, end, all)?.to
  }

  fun returnsToBlock(all: List<TabState>, id: TabId, block: TabId): Boolean {
    var current = all.firstOrNull { it.id == id } ?: return false
    val seen = HashSet<TabId>()
    while (seen.add(current.id)) {
      if (current.head == block) return true
      current = wayBack(all, current.id) ?: return false
    }
    return false
  }

  fun bridgeClosed(closing: List<TabState>, rest: List<TabState>) {
    val goneById = closing.associateBy { it.id }
    val aliveById = rest.associateBy { it.id }
    returns.entries.toList().forEach { (head, target) ->
      if (target !in goneById) return@forEach
      var next: TabId? = target
      val seen = HashSet<TabId>()
      while (next != null && next in goneById && seen.add(next)) {
        next = returns[goneById.getValue(next).head]
      }
      val destination = next?.let(aliveById::get) ?: return@forEach
      val pointsIntoOwnBlock = destination.head == head
      if (!pointsIntoOwnBlock) returns[head] = destination.id
    }
  }

  fun saved(heads: Set<TabId>, ids: Set<TabId>): Map<String, String> =
    returns.entries
      .filter { (head, item) -> head in heads && item in ids }
      .associate { (head, item) -> head.value to item.value }
}
