package dev.marzahn.sankaku.tabs

import kotlin.time.Instant

internal data class KeptRun(
  val kind: KeptRunKind,
  val ids: List<TabId>,
  val current: TabId,
  private val startedAt: Instant,
  val decided: Set<TabId> = emptySet(),
  val dropped: Map<TabId, String?> = emptyMap(),
  val over: Boolean = false,
  val endCard: TabId? = null,
  private val detours: RunDetours = RunDetours(),
) {
  operator fun contains(id: TabId) = id in ids

  fun survivors(all: List<TabState>): Map<TabId, TabState> {
    val present = all.associateBy { it.id }
    return buildMap { for (id in ids) present[id]?.let { put(id, it) } }
  }

  fun landing(queue: RunQueue, from: TabId, forward: Boolean): TabState? =
    detours.landing(queue, from, forward, ::keptOnTheWay) ?: landingInRun(survivors(queue.left), from, forward)

  private fun keptOnTheWay(tab: TabState): Boolean =
    tab.keptAt?.let { it > startedAt } == true && tab.id !in ids

  private fun landingInRun(left: Map<TabId, TabState>, from: TabId, forward: Boolean): TabState? {
    val place = left[current] ?: neighbourOf(current, left, forward) ?: neighbourOf(current, left, !forward)
    return if (place?.id == from) neighbourOf(from, left, forward) else place
  }

  private fun neighbourOf(id: TabId, left: Map<TabId, TabState>, forward: Boolean): TabState? {
    val at = ids.indexOf(id)
    val indices = if (forward) at + 1..ids.lastIndex else at - 1 downTo 0
    return indices.firstNotNullOfOrNull { left[ids[it]] }
  }

  fun opened(tab: TabState, from: TabId): KeptRun = when (tab.id) {
    current, from -> this
    else -> copy(detours = detours.opened(tab, from))
  }

  fun shown(tab: TabState, from: TabId): KeptRun {
    if (tab.id == current || tab.id == from) return this
    val along = detours.movedAlong(tab, from, ::keptOnTheWay)
    return when {
      along != null -> copy(detours = along)
      tab.id in ids -> copy(current = tab.id, detours = RunDetours())
      else -> copy(detours = detours.wentInto(tab, from))
    }
  }

  fun shownAgain(tab: TabState, from: TabId): KeptRun = if (tab.id in detours) this else shown(tab, from)

  fun reopened(renamed: Map<TabId, TabId>, stillLater: (TabId) -> Boolean): KeptRun {
    val back = ids.any { it in renamed }
    return copy(
      ids = ids.map { renamed[it] ?: it },
      current = renamed[current] ?: current,
      endCard = endCard?.let { renamed[it] ?: it },
      decided = decided.mapNotNullTo(mutableSetOf()) { id ->
        renamed[id]?.takeIf(stillLater) ?: id.takeIf { it !in renamed }
      },
      dropped = dropped.filterKeys { it !in renamed },
      over = over && !back,
      detours = detours.renamed(renamed),
    )
  }
}
