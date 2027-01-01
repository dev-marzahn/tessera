package dev.marzahn.sankaku.tabs

internal class LaterOpens {
  class WayOut(val opener: TabState, val to: TabState)

  private val openers = mutableMapOf<TabId, TabId>()

  fun opened(head: TabId, from: TabId) {
    val earlierFindOnHead = generateSequence(from) { openers[it] }.firstOrNull { openers[it] == head }
    earlierFindOnHead?.let(openers::remove)
    openers[head] = from
  }

  fun runEnd(all: List<TabState>, index: Int): Int {
    val line = OpenerLine(listOf(all[index].head))
    var end = blockEnd(all, index)
    while (end < all.lastIndex && line.joinsLineAt(all[end + 1].head) != null) end = blockEnd(all, end + 1)
    return end
  }

  fun wayOut(all: List<TabState>, end: Int, wayBackOf: (TabId) -> TabState?): WayOut? {
    val openersOutward = generateSequence(all[end].head) { openers[it] }.toList()
    val starts = startsOfRunsReaching(all, end, OpenerLine(openersOutward))
    for (opener in openersOutward) {
      val start = starts[opener] ?: continue
      val wayBack = wayBackOf(opener) ?: continue
      return WayOut(all[start], wayBack).takeIf { runEnd(all, start) == end }
    }
    return null
  }

  private fun startsOfRunsReaching(all: List<TabState>, end: Int, line: OpenerLine): Map<TabId, Int> {
    val starts = HashMap<TabId, Int>()
    val lastHead = all[end].head
    if ((end downTo 0).none { all[it].id == lastHead }) starts[lastHead] = end
    var lowestPositionSharedByLater = 0
    var last = end
    while (last >= 0) {
      val head = all[last].head
      val first = blockStart(all, last)
      val position = line.positionOf(head)
      if (position != null && position >= lowestPositionSharedByLater) {
        for (index in first..last) starts[all[index].id] = index
      }
      lowestPositionSharedByLater = maxOf(lowestPositionSharedByLater, line.joinsLineAt(head) ?: break)
      last = first - 1
    }
    return starts
  }

  fun rebuild(all: List<TabState>, openerOf: (FoundOn) -> TabState?) {
    val runs = UnfinishedRuns()
    all.forEachIndexed { index, tab ->
      if (tab.head == tab.id) {
        val opener = tab.foundOn?.let(openerOf)?.takeIf(runs::isUnfinished)
        if (opener != null) openers[tab.id] = opener.id
        runs.addSource(index, tab, opener)
      } else {
        runs.addToBlock(index, tab)
      }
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

  private inner class OpenerLine(outward: List<TabId>) {
    private val positions = outward.withIndex().associate { (position, opener) -> opener to position }
    private val joinsAt = HashMap<TabId, Int?>(positions)

    fun positionOf(head: TabId): Int? = positions[head]

    fun joinsLineAt(head: TabId): Int? {
      val unknown = generateSequence(openers[head]) { openers[it] }.takeWhile { it !in joinsAt }.toList()
      val nearest = openers[unknown.lastOrNull() ?: head]?.let(joinsAt::get)
      unknown.forEach { joinsAt[it] = nearest }
      return nearest
    }
  }
}

private class UnfinishedRuns {
  private val starts = ArrayDeque<TabState>()
  private val startedAt = HashMap<TabId, Int>()
  private val finishedAt = HashMap<TabId, Int>()

  fun isUnfinished(opener: TabState): Boolean = opener.id in startedAt && opener.id !in finishedAt

  fun addSource(index: Int, source: TabState, unfinishedOpener: TabState?) {
    val from = unfinishedOpener?.id?.takeIf { it == unfinishedOpener.head }
    finishUntil(index) { from != null && (it.head == from || isFoundFrom(it.head, from)) }
    start(index, source)
  }

  fun addToBlock(index: Int, item: TabState) {
    val continuesBlock = starts.lastOrNull()?.head == item.head
    if (!continuesBlock) finishUntil(index) { isFoundFrom(it.head, item.head) }
    start(index, item)
  }

  private fun isFoundFrom(opener: TabId, head: TabId): Boolean {
    val openerAt = startedAt[opener] ?: return false
    val runOfOpener = openerAt + 1..<(finishedAt[opener] ?: Int.MAX_VALUE)
    return startedAt[head] in runOfOpener
  }

  private fun start(index: Int, item: TabState) {
    startedAt[item.id] = index
    starts += item
  }

  private inline fun finishUntil(index: Int, goesOn: (TabState) -> Boolean) {
    while (starts.isNotEmpty() && !goesOn(starts.last())) finishedAt[starts.removeLast().id] = index
  }
}
