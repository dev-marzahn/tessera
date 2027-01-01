package dev.marzahn.sankaku.tabs

internal enum class Landing { InTheBase, InTheSearch, Back, On, OpenedForLater, FoundHere, FoundEarlier, NextFind }

internal class PlaceInFinds(
  val id: TabId,
  private val chain: List<Find>,
  private val finds: List<Find>,
  val baseItem: TabId,
  val isLeftBehind: Boolean,
) {
  val find: Find? get() = finds.firstOrNull()

  val isOnBase: Boolean get() = finds.isEmpty()

  val returnsTo: List<Find> get() = finds.drop(1)

  val depth: Int get() = finds.foldRight(0) { find, depth -> if (find.staysOnLevel) maxOf(depth, 1) else depth + 1 }

  private val isForLater get() = chain.firstOrNull()?.kind == FindKind.ForLater

  fun isFoundOn(item: TabId): Boolean = chain.any { it.on.id == item }

  private fun isFoundBeside(other: PlaceInFinds): Boolean = chain.any { other.isFoundOn(it.on.id) }

  fun isCountedWith(others: Landing): Boolean {
    val find = chain.firstOrNull() ?: return false
    val stillWaits = find.kind == FindKind.ForLater && (others == Landing.FoundHere || find.on.find != null)
    return !stillWaits && chain.drop(1).none { it.isToCome }
  }

  fun landingOn(other: PlaceInFinds, forward: Boolean): Landing = when {
    isOnBase && other.isOnBase -> Landing.InTheBase
    find != null && find?.search == other.find?.search -> Landing.InTheSearch
    waitsOn(other) -> Landing.Back
    other.isForLater -> Landing.OpenedForLater
    other.isOnBase -> if (forward) Landing.On else Landing.Back
    else -> landingOnFind(other, forward)
  }

  private fun waitsOn(other: PlaceInFinds): Boolean =
    other.id == baseItem && other.isOnBase || returnsTo.any { it.id == other.id }

  private fun landingOnFind(other: PlaceInFinds, forward: Boolean): Landing = when {
    other.isFoundOn(id) -> Landing.FoundHere
    other.isLeftBehind || !forward && !other.isFoundBeside(this) -> Landing.FoundEarlier
    else -> Landing.NextFind
  }
}

private val Find.staysOnLevel get() = kind == FindKind.KeptInSource || kind == FindKind.ForLater

private val Find.search get() = if (kind == FindKind.KeptInSource) on.id else id

internal fun Finds.keptWith(find: Find): List<Find> {
  val search = if (find.kind == FindKind.KeptInSource) find.on else find.spot
  return all.filter { it.kind == FindKind.KeptInSource && it.on.id == search.id && (it.on == search || it.isToCome) }
}

internal fun QueuePath.place(
  queue: PathQueue,
  visit: Visit = here,
  find: Find? = finds[visit.spot],
): PlaceInFinds {
  val chain = if (find == null) emptyList() else chainFrom(find)
  val root = chain.lastOrNull()
  val reachedFrom = if (root?.kind == FindKind.ForLater) headOf(visit.baseItem, queue) else visit.baseItem
  val isLeftBehind = root != null && root.on.id != reachedFrom
  val inFinds = if (isLeftBehind) chain else chain.dropLastWhile { base.bringsUpAsItsOwn(it) }
  return PlaceInFinds(visit.id, chain, inFinds, chain.getOrNull(inFinds.size)?.id ?: visit.baseItem, isLeftBehind)
}

private fun QueuePath.chainFrom(find: Find): List<Find> =
  listOf(find) + finds.outward(find.on).mapNotNull(finds::get)

private fun PathBase.bringsUpAsItsOwn(find: Find) =
  find.kind == FindKind.KeptInSource || (this == PathBase.Queue && find.kind == FindKind.ForLater)

internal fun QueuePath.baseItemBeside(item: TabId, queue: PathQueue): TabId? {
  val order = baseOrder(queue)
  return (order.before(item) + order.after(item)).firstOrNull { queue.shows(it.id) && !isInFinds(it.id) }?.id
}

private fun QueuePath.isInFinds(item: TabId): Boolean =
  finds.all.any { find -> find.id == item && !chainFrom(find).all { base.bringsUpAsItsOwn(it) } }

internal class WayOut(val levels: Set<Find>, val base: TabId?)

internal fun QueuePath.wayOut(queue: PathQueue): WayOut {
  val returnsTo = place(queue).returnsTo
  val levels = LinkedHashSet<Find>()
  for (landing in PathWalk(this, queue).landings()) {
    val next = place(queue, landing.visit, landing.find ?: finds[landing.visit.spot])
    if (next.isOnBase) return WayOut(levels, next.id)
    levels += returnsTo.filter { it.spot == landing.visit.spot }
  }
  return WayOut(levels, base = null)
}

internal fun QueuePath.countToCome(found: Landing, queue: PathQueue): Int = PathWalk(this, queue).landings()
  .map { place(queue, it.visit, it.find) }
  .count { (found != Landing.FoundHere || it.isFoundOn(shown)) && it.isCountedWith(found) }
