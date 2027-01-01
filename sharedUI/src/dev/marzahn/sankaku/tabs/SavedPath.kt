@file:UseSerializers(TabIdSerializer::class)

package dev.marzahn.sankaku.tabs

import kotlin.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

@ConsistentCopyVisibility
@Serializable
data class SavedPath internal constructor(
  internal val path: QueuePath,
  internal val walkedTo: Set<Int> = emptySet(),
  internal val undecided: Set<TabId> = emptySet(),
  internal val run: SavedRun? = null,
) {
  internal fun restored(queue: PathQueue, later: Set<TabId>): QueuePath =
    path.withWalksTo(walkedTo, queue).copy(swipedPast = later - undecided)
}

internal fun QueuePath.saved(
  queue: PathQueue,
  reopenable: Set<TabId>,
  later: Set<TabId>,
  run: SavedRun? = null,
): SavedPath {
  val visits = trail.filter { it.id in queue || it.id in reopenable || it == here || it == trail.last() || it.isPlace }
  val leftOut = BaseWalks(this, queue).visitsInside(visits)
  val kept = visits.filterIndexed { at, _ -> at !in leftOut }
  val path = copy(trail = kept, position = kept.indexOf(here), swipedPast = emptySet())
  return SavedPath(
    path = path.copy(gone = path.goneStillHeld(queue)),
    walkedTo = leftOut.filter { it + 1 !in leftOut }.mapTo(LinkedHashSet()) { visits[it + 1].step },
    undecided = later - swipedPast,
    run = run,
  )
}

private class BaseWalks(path: QueuePath, private val queue: PathQueue) {
  private val order = path.baseOrder(queue)
  private val shownAsFinds = path.goneThrough()
  private val stepsInUse = path.finds.all.mapNotNullTo(HashSet()) { it.shownAt } + path.history + path.here.step

  fun visitsInside(trail: List<Visit>): Set<Int> = (1 until trail.lastIndex).filterTo(LinkedHashSet()) { at ->
    val visit = trail[at]
    val isReadFromTheBase = visit.id in queue && visit.id !in shownAsFinds && visit.step !in stepsInUse
    isReadFromTheBase && isWalk(trail[at - 1], visit) && isWalk(visit, trail[at + 1])
  }

  private fun isWalk(from: Visit, to: Visit): Boolean {
    if (!from.isOnBase || !to.isOnBase || to.isPlace) return false
    return order.after(from.id).firstOrNull { it.id == to.id || !isPassedOver(it) }?.id == to.id
  }

  fun between(from: TabId, to: TabId): Sequence<PathItem> =
    order.after(from).takeWhile { it.id != to }.filterNot(::isPassedOver)

  private fun isPassedOver(item: PathItem) = item.id !in queue || item.id in shownAsFinds
}

private fun QueuePath.withWalksTo(ends: Set<Int>, queue: PathQueue): QueuePath {
  if (ends.isEmpty()) return this
  val walks = BaseWalks(this, queue)
  var step = steps
  fun walk(from: TabId, to: TabId): List<Visit> =
    walks.between(from, to).map { Visit(++step, Spot(it.id), it.id) }.toList()
  val whole = trail.flatMapIndexed { at, visit ->
    if (visit.step in ends) walk(from = trail[at - 1].id, to = visit.id) + visit else listOf(visit)
  }
  return copy(trail = whole, position = whole.indexOf(here), steps = step)
}

@Serializable
internal data class SavedRun(
  val kind: KeptRunKind,
  val decided: List<Int> = emptyList(),
  val dropped: Map<Int, String?> = emptyMap(),
  val endCard: TabId? = null,
) {
  fun restored(ids: List<TabId>, current: TabId, startedAt: Instant) = KeptRun(
    kind = kind,
    ids = ids,
    current = current,
    startedAt = startedAt,
    decided = decided.mapTo(LinkedHashSet(), ids::get),
    dropped = dropped.mapKeys { (place, _) -> ids[place] },
    endCard = endCard,
  )
}

internal fun KeptRun.saved(): SavedRun {
  val places = ids.withIndex().associate { (place, id) -> id to place }
  return SavedRun(
    kind = kind,
    decided = decided.map(places::getValue).sorted(),
    dropped = dropped.mapKeys { (id, _) -> places.getValue(id) },
    endCard = endCard,
  )
}

internal class PathAtLaunch(val path: QueuePath, val run: KeptRun? = null)

internal fun SavedTabs.pathAtLaunch(queue: PathQueue, shown: TabId, now: Instant): PathAtLaunch {
  val later = laterItems()
  val saved = path ?: return PathAtLaunch(pathOfSteps(queue, shown).copy(swipedPast = later))
  val restored = saved.restored(queue, later)
  val run = (restored.base as? PathBase.Run)?.let { saved.run?.restored(it.ids, restored.here.baseItem, now) }
  val goesOn = restored.shown == shown && (restored.base == PathBase.Queue || run != null)
  return if (goesOn) PathAtLaunch(restored, run) else PathAtLaunch(restored.placeChosen(shown, PathBase.Queue))
}

internal fun SavedTabs.withPath(path: QueuePath, queue: PathQueue, run: KeptRun?): SavedTabs {
  val reopenable = reopenableItems().mapNotNullTo(HashSet()) { it.id?.let(::TabId) }
  return copy(path = path.saved(queue, reopenable, laterItems(), run?.saved()))
}

private fun SavedTabs.reopenableItems(): List<SavedClosedMember> = closed.flatMap { it.members }

private fun SavedTabs.laterItems(): Set<TabId> {
  val open = tabs.filter { it.later == true }.map { it.id }
  val reopenable = reopenableItems().filter { it.later == true }.mapNotNull { it.id }
  return (open + reopenable).mapTo(LinkedHashSet(), ::TabId)
}

private fun SavedTabs.pathOfSteps(queue: PathQueue, shown: TabId): QueuePath {
  val stepsLeft = jumps.filter { TabId(it.from) in queue }.toMutableList()
  val openers = tabs.associate { TabId(it.id) to it.openedFrom?.let(::TabId) }
  fun cameFrom(id: TabId): TabId? {
    val newest = stepsLeft.indexOfLast { it.to == id.value }
    return if (newest >= 0) {
      TabId(stepsLeft.removeAt(newest).from)
    } else {
      openers[id]?.takeIf { queue.isSource(id) && it in queue }
    }
  }
  val items = generateSequence(shown, ::cameFrom).take(REMEMBERED_STEPS + 1).toList().asReversed()
  return items.drop(1).fold(QueuePath(PathBase.Queue, items.first())) { path, item -> path.placeChosen(item) }
}
