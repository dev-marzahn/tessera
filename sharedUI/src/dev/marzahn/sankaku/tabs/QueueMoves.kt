package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.platformIsTouch

enum class MoveRules {
  WayBack,
  Path,
  ;

  companion object {
    val ofThisPlatform: MoveRules = if (platformIsTouch) Path else WayBack
  }
}

internal data class Step(
  val landing: TabState,
  val arrival: Arrival,
  val movesOn: Boolean = false,
  val doneWith: TabState? = null,
  val take: () -> Unit = {},
)

internal class OpenQueue(private val currentIndex: () -> QueueIndex, private val active: () -> TabId) {
  val index: QueueIndex get() = currentIndex()

  val items: List<TabState> get() = index.tabs

  val shown: TabId get() = active()

  val at: Int get() = index.indexOf(shown)

  fun openerOf(tab: TabState): TabState? = tab.openedFrom?.let(index::tabOf)?.takeIf { it !== tab }
}

internal class Leaving(val gone: Set<TabId>, val forward: Boolean = true, val backTo: TabState? = null)

internal enum class RunAfterwards { GoesOn, ShowsItsEnd, Ends }

internal class Departure(
  val run: RunAfterwards,
  val step: Step? = null,
  val wayBack: TabId? = null,
  val handedOver: Jump? = null,
) {
  val landing: TabState? get() = step?.landing
}

internal data class RunStart(val post: TabId, val comesNext: Boolean = false)

internal sealed interface AfterFind {
  data class BaseGoesOn(val start: RunStart? = null) : AfterFind

  data object RunEnds : AfterFind

  data class RunStarts(val ids: List<TabId>, val start: RunStart) : AfterFind
}

internal sealed interface QueueChange {
  data class RunStarted(val ids: List<TabId>, val first: TabId) : QueueChange

  data object RunEnded : QueueChange

  data class FindChosen(val id: TabId, val listed: List<TabId>, val then: AfterFind) : QueueChange

  data class SourceEntered(val source: TabId) : QueueChange

  data object SourceExited : QueueChange

  data class Kept(val id: TabId) : QueueChange

  data class KeptAnew(val id: TabId) : QueueChange

  data class OpenedForLater(val id: TabId) : QueueChange

  data object MovedOnToTheEnd : QueueChange

  data class Reopened(val newIds: Map<TabId, TabId>, val shown: TabId?) : QueueChange

  data object Cleared : QueueChange

  sealed interface OfWayBack : QueueChange

  data class SearchReturnsTo(val search: TabId, val item: TabId) : OfWayBack

  data class ReopenedSearchReturnsTo(val search: TabId, val item: TabId) : OfWayBack

  data class WentToSource(val source: TabId, val from: TabId) : OfWayBack

  data class WayBackForgotten(val search: TabId) : OfWayBack
}

internal class PathNow(val path: QueuePath, val queue: PathQueue)

internal interface QueueMoves {
  val path: QueuePath?

  val pathNow: PathNow? get() = null

  fun step(forward: Boolean): Step?

  fun stepOnto(landing: TabState, forward: Boolean): Step

  fun stepBack(): Step?

  fun returnStep(tab: TabState): Step?

  fun shown(tab: TabState, arrival: Arrival): KeptRun?

  fun left(leaving: Leaving): Departure

  fun hasLeft(source: TabId): Boolean

  fun nextLeaves(source: TabId): Boolean

  fun isDecided(id: TabId): Boolean

  fun changed(change: QueueChange)
}

internal fun OpenQueue.nearestLeft(leaving: Leaving): TabState? {
  val after = items.drop(at + 1).firstOrNull { it.id !in leaving.gone }
  val before = items.take(at).lastOrNull { it.id !in leaving.gone }
  return if (leaving.forward) after ?: before else before ?: after
}
