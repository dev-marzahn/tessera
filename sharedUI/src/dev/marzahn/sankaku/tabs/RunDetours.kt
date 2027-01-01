package dev.marzahn.sankaku.tabs

internal data class Detour(val into: TabId, val openedFrom: TabId, val outer: Detour?) {
  val outward: Sequence<Detour> get() = generateSequence(this) { it.outer }

  fun renamed(ids: Map<TabId, TabId>): Detour =
    Detour(ids[into] ?: into, ids[openedFrom] ?: openedFrom, outer?.renamed(ids))
}

internal class RunQueue(
  val all: List<TabState>,
  private val gone: Set<TabId> = emptySet(),
  private val viewed: (TabState) -> Boolean,
) {
  val left: List<TabState> get() = if (gone.isEmpty()) all else all.filter(::holds)

  fun holds(tab: TabState): Boolean = tab.id !in gone

  fun find(id: TabId): TabState? = all.firstOrNull { it.id == id && holds(it) }

  fun isUnseen(tab: TabState): Boolean = holds(tab) && !viewed(tab)
}

internal data class RunDetours(private val shownOn: Map<TabId, Detour> = emptyMap()) {
  operator fun contains(id: TabId): Boolean = id in shownOn

  fun landing(queue: RunQueue, shown: TabId, forward: Boolean, keptOnTheWay: (TabState) -> Boolean): TabState? {
    val detour = shownOn[shown] ?: return null
    fun posts(of: Detour) = queue.all.filter { it.isDetourPostOf(of, keptOnTheWay) }
    return stepWithin(detour, posts(detour), queue, shown, forward)
      ?: queue.find(detour.openedFrom)
      ?: detour.outward.drop(1).firstNotNullOfOrNull { outer ->
        val rejoined =
          if (forward) posts(outer).firstOrNull { it.id != shown && queue.isUnseen(it) } else queue.find(outer.into)
        rejoined ?: queue.find(outer.openedFrom)
      }
  }

  private fun stepWithin(
    detour: Detour,
    posts: List<TabState>,
    queue: RunQueue,
    shown: TabId,
    forward: Boolean,
  ): TabState? {
    val at = posts.indexOfFirst { it.id == shown }
    return when {
      forward -> posts.drop(at + 1).firstOrNull(queue::isUnseen)
      at >= 0 -> posts.take(at).lastOrNull(queue::holds) ?: queue.find(detour.into)
      else -> null
    }
  }

  private fun TabState.isDetourPostOf(detour: Detour, keptOnTheWay: (TabState) -> Boolean): Boolean =
    block == detour.into && keptOnTheWay(this) && detour.outward.none { it.openedFrom == id }

  fun wentInto(tab: TabState, from: TabId): RunDetours =
    copy(shownOn = shownOn + (tab.id to Detour(tab.id, from, shownOn[from])))

  fun opened(tab: TabState, from: TabId): RunDetours =
    onPath(tab, from) { it.into == tab.id } ?: wentInto(tab, from)

  fun movedAlong(tab: TabState, from: TabId, keptOnTheWay: (TabState) -> Boolean): RunDetours? =
    onPath(tab, from) { it.into == tab.id || tab.isDetourPostOf(it, keptOnTheWay) }

  private fun onPath(tab: TabState, from: TabId, holds: (Detour) -> Boolean): RunDetours? {
    val path = shownOn[from]?.outward.orEmpty()
    val returning = path.firstOrNull { it.openedFrom == tab.id }
    val staying = path.firstOrNull(holds)
    return when {
      returning != null -> copy(shownOn = shownOn - tab.id + listOfNotNull(returning.outer?.let { tab.id to it }))
      staying != null -> copy(shownOn = shownOn + (tab.id to staying))
      else -> null
    }
  }

  fun renamed(ids: Map<TabId, TabId>): RunDetours =
    RunDetours(shownOn.entries.associate { (id, detour) -> (ids[id] ?: id) to detour.renamed(ids) })
}
