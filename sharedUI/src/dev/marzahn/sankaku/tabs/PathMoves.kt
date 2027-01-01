package dev.marzahn.sankaku.tabs

internal fun QueuePath.forward(queue: PathQueue): QueuePath? {
  val next = steppedForward(queue) ?: return null
  return if (leavesUndecided(next, queue)) next else next.copy(swipedPast = swipedPast + shown)
}

private fun QueuePath.leavesUndecided(next: QueuePath, queue: PathQueue): Boolean {
  val foundOnShown = next.finds.outward(next.here.spot).mapNotNull(next.finds::get).filter { it.on.id == shown }
  return foundOnShown.any { !queue.isSource(shown) || it.returnsToItsItem }
}

internal fun QueuePath.movedOnToTheEnd(): QueuePath = copy(swipedPast = swipedPast + shown)

internal fun QueuePath.undecided(id: TabId): QueuePath = copy(swipedPast = swipedPast - id)

internal fun QueuePath.steppedForward(queue: PathQueue): QueuePath? {
  val walk = PathWalk(this, queue)
  val visit = walk.landings().firstOrNull()?.visit ?: return null
  val path = if (visit in retraced) trail else trail + visit
  return copy(
    trail = path,
    position = path.lastIndexOf(visit),
    finds = Finds(walk.findsNow),
    history = historyFromHere,
    steps = maxOf(steps, visit.step),
  )
}

internal fun QueuePath.swipeBack(queue: PathQueue): QueuePath? {
  val before = (position - 1 downTo placeIndex).firstOrNull { isAnotherItem(trail[it], queue) }
  return if (before != null) {
    copy(position = before, history = historyFromHere)
  } else {
    baseItemBeforeThePlace(queue)?.let(::startingEarlierAt)
  }
}

internal fun QueuePath.isAnotherItem(visit: Visit, queue: PathQueue): Boolean =
  visit.id != shown && queue.shows(visit.id)

private fun QueuePath.baseItemBeforeThePlace(queue: PathQueue): TabId? {
  val passed = goneThrough()
  return baseOrder(queue).before(trail[placeIndex].baseItem).firstOrNull { !it.hidden && it.id !in passed }?.id
}

private fun QueuePath.startingEarlierAt(item: TabId): QueuePath {
  val start = placeIndex
  val place = trail[start]
  val earlier = Visit(steps + 1, Spot(item), item, place.placeChosenAt)
  return copy(
    trail = trail.take(start) + earlier + place.copy(placeChosenAt = null) + trail.drop(start + 1),
    position = start,
    history = historyFromHere,
    steps = steps + 1,
  )
}

internal fun QueuePath.placeChosen(place: TabId, base: PathBase = this.base): QueuePath {
  val sameBase = base == this.base
  val steppedFrom = if (sameBase) historyFromHere else emptyList()
  val chosen = Visit(steps + 1, Spot(place), place, placeChosenAt = steps + 1)
  val path = trailSteppedOver(steppedFrom) + chosen
  return copy(
    base = base,
    trail = path,
    position = path.lastIndex,
    finds = finds.shown(chosen).stillUsedBy(path),
    history = steppedFrom,
    round = if (sameBase) round else round + 1,
    steps = steps + 1,
  )
}

private fun QueuePath.trailSteppedOver(history: List<Int>): List<Visit> {
  val first = trail.indexOfFirst { it.step in history }
  if (first < 0) return emptyList()
  val place = trail.take(first + 1).indexOfLast { it.placeChosenAt != null }
  return trail.drop(place)
}
