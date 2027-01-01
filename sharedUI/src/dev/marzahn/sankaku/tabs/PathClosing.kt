package dev.marzahn.sankaku.tabs

internal fun QueuePath.itemsLeft(before: PathQueue, after: PathQueue): QueuePath {
  val path = copy(gone = goneFrom(QueueOrder(before, gone).all(), heldInBase(), itemBefore = null, after))
  return if (shown in after) path else path.landedAfterClose(after) ?: path
}

private fun QueuePath.landedAfterClose(queue: PathQueue): QueuePath? {
  val landed = steppedForward(queue) ?: return null
  val isAdded = landed.here !in trail
  return if (isAdded) landed.copy(trail = trail + landed.here.copy(addedByClose = true)) else landed
}

internal fun goneFrom(
  order: Sequence<PathItem>,
  held: Set<TabId>,
  itemBefore: TabId?,
  queue: PathQueue,
): List<GoneItem> {
  var previous = itemBefore
  return buildList {
    for (item in order) {
      val isGone = item.id !in queue
      if (isGone && item.id !in held) continue
      if (isGone) add(GoneItem(item.copy(hidden = true), previous))
      previous = item.id
    }
  }
}

internal fun QueuePath.heldInBase(): Set<TabId> {
  val held = trail.mapTo(HashSet()) { it.baseItem }
  finds.all.filter { it.on.find == null }.forEach { held += listOf(it.on.id, it.baseItem) }
  return held
}

internal fun QueuePath.reopened(newIds: Map<TabId, TabId>, show: TabId?): QueuePath {
  val path = renamed(newIds)
  val visits = path.trail.filter { it.id == show }
  val cameFrom = visits.firstOrNull { it.step == path.history.lastOrNull() }
  return when {
    visits.isEmpty() || show == path.shown -> path
    cameFrom != null -> path.beforeLandingFrom(cameFrom)
    else -> path.standingAt(visits.last()).copy(history = path.historyFromHere)
  }
}

private fun QueuePath.beforeLandingFrom(closed: Visit): QueuePath {
  val earlier = history.dropLast(1)
  val path = if (here.step in earlier) this else withoutTheLanding()
  return path.standingAt(closed).copy(history = earlier)
}

private fun QueuePath.withoutTheLanding(): QueuePath = copy(
  trail = if (here.addedByClose) trail - here else trail,
  finds = finds.toComeAgain(here.step),
)

private fun QueuePath.renamed(newIds: Map<TabId, TabId>): QueuePath {
  fun TabId.now() = newIds[this] ?: this
  fun Spot.now() = copy(id = id.now())
  fun PathItem.now() = copy(id = id.now(), head = head.now())
  return copy(
    base = when (base) {
      PathBase.Queue -> base
      is PathBase.Run -> PathBase.Run(base.ids.map { it.now() })
      is PathBase.Source -> PathBase.Source(base.head.now())
    },
    trail = trail.map { it.copy(spot = it.spot.now(), baseItem = it.baseItem.now()) },
    finds = Finds(finds.all.map { it.copy(id = it.id.now(), on = it.on.now(), baseItem = it.baseItem.now()) }),
    gone = gone.map { GoneItem(it.item.now(), it.after?.now()) },
    swipedPast = swipedPast.mapTo(LinkedHashSet()) { it.now() },
  )
}
