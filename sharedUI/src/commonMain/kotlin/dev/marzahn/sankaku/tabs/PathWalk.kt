package dev.marzahn.sankaku.tabs

internal class PathWalk(private val path: QueuePath, private val queue: PathQueue) {
  class Landing(val visit: Visit, val find: Find?)

  private val order = path.baseOrder(queue)
  private val finds = WalkedFinds(path, queue)
  private val base = WalkedBase(path, queue, order)

  val findsNow: List<Find> get() = finds.all

  fun landings(): Sequence<Landing> = sequence {
    var shown = path.shown
    for (landing in allLandings()) {
      if (landing.visit.id != shown) yield(landing)
      shown = landing.visit.id
    }
  }

  private fun allLandings(): Sequence<Landing> = sequence {
    for (visit in path.retraced) if (queue.shows(visit.id)) yield(landOn(visit))
    var spot = path.trail.last().spot
    var step = path.steps
    while (true) {
      spot = finds.firstFoundOn(spot) ?: leave(spot) ?: break
      yield(landOn(Visit(++step, spot, base.item)))
    }
  }

  fun toCome(find: Find): FindToCome {
    val asFound = path.finds.byKey.getValue(find.key).on
    val foundOn = (finds.outward(find.on) + path.finds.outward(asFound))
      .filter { finds[it] == null || canShowAgain(it) }
      .map { it.id }
    return FindToCome(find.id, foundOn.distinct().toList(), find.on.id.takeIf { find.kind == FindKind.ForLater })
  }

  private fun landOn(visit: Visit): Landing {
    val find = finds.show(visit)
    if (find != null) base.passOver(visit.id)
    return Landing(visit, find)
  }

  private fun leave(spot: Spot): Spot? {
    val find = finds[spot] ?: return baseGoesOn()
    return finds.firstWaitingFor(spot) ?: when (find.kind) {
      FindKind.ForLater -> foundOnLastOf(find.on) ?: leave(find.on)
      FindKind.KeptInSource -> finds.firstFoundOn(find.on) ?: leave(find.on)
      else -> finds.firstFoundOn(find.on) ?: find.on.takeIf(::canShowAgain) ?: leave(find.on)
    }
  }

  private fun foundOnLastOf(source: Spot): Spot? =
    if (source.find == null) finds.firstFoundOn(Spot(base.item)) else null

  private fun canShowAgain(spot: Spot): Boolean {
    val find = finds[spot]
    val isStillOnPath = if (find == null) spot.id == base.item else !find.left
    return isStillOnPath && queue.shows(spot.id)
  }

  private fun baseGoesOn(): Spot? {
    val head = base.head
    return finds.firstWaitingFor(Spot(head))?.takeUnless { base.hasMoreFrom(head) }
      ?: base.goOn { item -> Spot(item.id).takeIf { base.isAhead(item) } ?: finds.firstFoundOn(Spot(item.id)) }
      ?: finds.firstLeftBehind(order)
  }
}
