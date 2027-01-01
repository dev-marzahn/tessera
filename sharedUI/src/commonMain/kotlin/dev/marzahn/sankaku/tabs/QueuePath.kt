@file:UseSerializers(TabIdSerializer::class)

package dev.marzahn.sankaku.tabs

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

private const val REMEMBERED_STEPS = 50

@Serializable
internal data class QueuePath(
  val base: PathBase,
  val trail: List<Visit>,
  val position: Int = trail.lastIndex,
  val finds: Finds = Finds(),
  val gone: List<GoneItem> = emptyList(),
  val swipedPast: Set<TabId> = emptySet(),
  val history: List<Int> = emptyList(),
  val round: Int = 0,
  val steps: Int = 0,
) {
  constructor(base: PathBase, place: TabId) : this(base, listOf(Visit(0, Spot(place), place, placeChosenAt = 0)))

  val here: Visit get() = trail[position]

  val shown: TabId get() = here.id

  val retraced: List<Visit> get() = trail.drop(position + 1)

  val placeIndex: Int get() = trail.indexOfLast { it.placeChosenAt != null }

  val historyFromHere: List<Int> get() = (history + here.step).takeLast(REMEMBERED_STEPS)

  fun goneThrough(): Set<TabId> {
    val since = trail[placeIndex].placeChosenAt ?: 0
    return finds.all.filter { it.shownAt != null && it.shownAt >= since }.mapTo(HashSet()) { it.id }
  }

  fun bringsUp(find: Find): Boolean = base == PathBase.Queue || find.round == round

  fun isDecided(id: TabId, queue: PathQueue): Boolean = id in swipedPast || id !in queue

  fun baseOrder(queue: PathQueue): BaseOrder = when (base) {
    PathBase.Queue -> QueueOrder(queue, gone)
    is PathBase.Source -> QueueOrder(queue, gone, base.head)
    is PathBase.Run -> RunOrder(base, queue, gone)
  }

  fun headOf(id: TabId, queue: PathQueue): TabId =
    (queue.find(id) ?: gone.firstOrNull { it.item.id == id }?.item)?.head ?: id

  fun toCome(queue: PathQueue): List<FindToCome> {
    val walk = PathWalk(this, queue)
    return walk.landings().mapNotNull { it.find }.map(walk::toCome).toList()
  }

  fun withAhead(ahead: Int, visits: List<Visit>): List<Visit> {
    val at = position + 1 + ahead
    return trail.take(at) + visits + trail.drop(at)
  }
}
