package dev.marzahn.sankaku.tabs

internal fun QueuePath.opened(id: TabId, queue: PathQueue): QueuePath {
  if (id == shown) return this
  val returned = returnsAhead().firstOrNull { it.id == id }
  return if (returned != null) returnedTo(returned) else wentInto(id, queue)
}

private fun QueuePath.wentInto(id: TabId, queue: PathQueue): QueuePath {
  val find = newFind(id, FindKind.opened(search = queue.isSource(id))).copy(shownAt = steps + 1)
  val entered = visitTo(find.spot)
  val returnsLater = retraced.isNotEmpty() && foundHereAhead() == 0
  return copy(
    trail = withAhead(0, listOf(entered) + returnTo(here.spot, returnsLater)),
    position = position + 1,
    finds = finds.shown(entered) + find,
    history = historyFromHere,
    steps = steps + 2,
  )
}

private fun QueuePath.returnedTo(spot: Spot): QueuePath {
  val leaving = finds.outward(here.spot).takeWhile { it != spot }.mapNotNullTo(HashSet()) { it.find }
  val again = retraced.indexOfFirst { it.spot == spot }
  val passed = retraced.take(maxOf(again, 0)).filter { finds[it.spot]?.isToCome == true }
  val rest = if (again < 0) emptyList() else retraced.drop(again + 1)
  val shownAgain = visitTo(spot)
  return copy(
    trail = trail.take(position + 1) + shownAgain + passed + returnTo(spot, passed.isNotEmpty()) + rest,
    position = position + 1,
    finds = finds.left(leaving),
    history = historyFromHere,
    steps = steps + 2,
  )
}

internal fun QueuePath.kept(id: TabId, queue: PathQueue): QueuePath {
  val ahead = foundHereAhead()
  val find = newFind(id, FindKind.kept(inSource = queue.isSource(shown)))
  val returning = returnTo(here.spot, returnsLater = ahead == 0 && find.returnsToItsItem)
  return when {
    isOnPath(id) -> this
    retraced.isEmpty() -> copy(finds = finds + find, steps = steps + 1)
    else -> copy(
      trail = withAhead(ahead, listOf(visitTo(find.spot)) + returning),
      finds = finds + find,
      steps = steps + 2,
    )
  }
}

internal fun QueuePath.newFind(id: TabId, kind: FindKind) =
  Find(steps + 1, id, kind, here.spot, here.baseItem, round)

private fun QueuePath.visitTo(spot: Spot) = Visit(steps + 1, spot, here.baseItem)

private fun QueuePath.returnTo(spot: Spot, returnsLater: Boolean): List<Visit> =
  if (returnsLater) listOf(visitTo(spot).copy(step = steps + 2)) else emptyList()

internal fun QueuePath.isOnPath(id: TabId): Boolean =
  id == shown || returnsAhead().any { it.id == id } || finds.all.any { it.isToCome && it.id == id }

private fun QueuePath.returnsAhead(): Sequence<Spot> = finds.outward(here.spot)
  .mapNotNull(finds::get)
  .filter { it.returnsToItsItem }
  .map { it.on }
  .filter { spot -> finds[spot]?.let { !it.left } ?: (spot.id == here.baseItem) }

internal fun QueuePath.shownOrReturnedTo(): Set<TabId> = returnsAhead().mapTo(hashSetOf(shown)) { it.id }

private fun QueuePath.foundHereAhead(): Int = retraced.takeWhile { visit ->
  finds[visit.spot]?.let { it.isToCome && it.on == here.spot && it.kind != FindKind.ForLater } == true
}.size
