package dev.marzahn.sankaku.tabs

internal fun QueuePath.openedForLater(id: TabId, queue: PathQueue): QueuePath {
  if (isOnPath(id)) return this
  val source = finds.outward(here.spot).firstOrNull { finds[it]?.isSearch == true }
    ?: Spot(headOf(here.baseItem, queue))
  val find = newFind(id, FindKind.ForLater).copy(on = source)
  val ahead = retracedFrom(source, queue)
  val waitsOnTrail = ahead < retraced.size && !baseHasMoreFrom(source, queue)
  val visit = Visit(steps + 1, find.spot, trail[position + ahead].baseItem)
  return copy(
    trail = if (waitsOnTrail) withAhead(ahead, listOf(visit)) else trail,
    finds = finds + find,
    steps = steps + 1,
  )
}

private fun QueuePath.retracedFrom(source: Spot, queue: PathQueue): Int = 1 + retraced.indexOfLast { visit ->
  if (source.find == null) headOf(visit.baseItem, queue) == source.id else source in finds.outward(visit.spot)
}

private fun QueuePath.baseHasMoreFrom(source: Spot, queue: PathQueue): Boolean =
  source.find == null && WalkedBase(this, queue).hasMoreFrom(source.id)
