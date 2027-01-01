package dev.marzahn.sankaku.tabs

internal fun PathNow.blocksAhead(): Sequence<TabId> =
  PathWalk(path, queue).landings().mapNotNull { queue.find(it.visit.id)?.head }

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

  fun toCome(): List<FindToCome> {
    val landings = landings().toList()
    val findsShownFromHere = landings.map { it.visit.spot }.filter { it.find != null }
    val shownFromHere = findsShownFromHere.mapTo(hashSetOf(path.shown)) { it.id }
    return landings.mapNotNull { it.find }.map { toCome(it, shownFromHere) }
  }

  private fun toCome(find: Find, shownFromHere: Set<TabId>): FindToCome {
    val asFound = path.finds.byKey.getValue(find.key).on
    val foundOn = (finds.outward(find.on) + path.finds.outward(asFound))
      .filter { finds[it] == null || it.id in shownFromHere }
      .map { it.id }
    val outermostLeft = generateSequence(find) { inner -> finds[inner.on]?.takeIf { it.id !in shownFromHere } }.last()
    return FindToCome(
      find.id,
      foundOn.distinct().toList(),
      waitsFor = find.sourceWaitedFor,
      afterPostsOf = outermostLeft.sourceWaitedFor,
    )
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
