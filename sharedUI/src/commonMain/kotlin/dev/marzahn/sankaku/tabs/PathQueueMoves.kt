package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal class PathQueueMoves(
  path: QueuePath,
  private val open: OpenQueue,
  private val run: () -> KeptRun?,
  private val isJustOpened: (TabState) -> Boolean,
  private val gOnlyFilter: GOnlyFilter,
) : QueueMoves {
  private class ReadQueue(val index: QueueIndex, val hidden: NotG?) {
    val items = index.tabs.toPathQueue(hidden)
  }

  override var path by mutableStateOf(path)
    private set

  private var read: ReadQueue? = null

  private val queue: PathQueue
    get() {
      val index = open.index
      val hidden = gOnlyFilter.hiddenNow()
      val last = read?.takeIf { it.index === index && it.hidden == hidden }
      return (last ?: ReadQueue(index, hidden).also { read = it }).items
    }

  private val fromShown: QueuePath get() = path.standingOn(open.shown, queue)

  override val pathNow: PathNow get() = PathNow(fromShown, queue)

  override val pathNow: PathNow get() = PathNow(fromShown, queue)

  private val steppedBack: QueuePath? get() = (fromShown.back(queue) as? PathBack.GoesTo)?.path

  override fun step(forward: Boolean): Step? {
    val from = fromShown
    val next = (if (forward) from.forward(queue) else from.swipeBack(queue)) ?: return null
    return stepTo(next)?.copy(
      movesOn = forward && from.shown in next.swipedPast,
      doneWith = from.searchLeftFor(next, queue)?.let(open.index::tabOf),
    )
  }

  private fun stepTo(next: QueuePath): Step? =
    open.index.tabOf(next.shown)?.let { Step(it, Arrival.Back) { path = next } }

  override fun stepOnto(landing: TabState, forward: Boolean): Step =
    Step(landing, Arrival.ChosenRow, movesOn = forward)

  override fun returnStep(tab: TabState): Step? =
    if (tab.backStackSize == 1 && !isJustOpened(tab)) steppedBack?.let(::stepTo) else null

  override fun stepBack(): Step? =
    (steppedBack ?: fromShown.swipeBack(queue)?.copy(history = emptyList()))?.let(::stepTo)

  override fun shown(tab: TabState, arrival: Arrival): KeptRun? {
    path = path.arrivedAt(tab, arrival, queue)
    return run()?.copy(current = path.here.baseItem)
  }

  override fun left(leaving: Leaving): Departure {
    val rest = open.items.filter { it.id !in leaving.gone }.toPathQueue(gOnlyFilter.hiddenNow())
    val landed = (steppedBack.takeIf { leaving.backTo != null } ?: path).itemsLeft(queue, rest)
    val goesOn = landed.shown in rest
    path = if (goesOn) landed else landed.swipeBack(rest) ?: landed
    if (open.shown !in leaving.gone) return Departure(RunAfterwards.GoesOn)
    val isRunOver = !goesOn && path.base.isRunWithoutPostsIn(rest)
    val landing = leaving.backTo
      ?: open.index.tabOf(path.shown)?.takeIf { it.id in rest }
      ?: open.nearestShown(leaving, rest)
    return Departure(
      run = if (isRunOver) RunAfterwards.ShowsItsEnd else RunAfterwards.GoesOn,
      step = landing?.let { Step(it, Arrival.Back) },
    )
  }

  override fun hasLeft(source: TabId): Boolean = path.base != PathBase.Source(source)

  override fun nextLeaves(source: TabId): Boolean = hasLeft(source) || fromShown.forward(queue) == null

  override fun isDecided(id: TabId): Boolean = path.isDecided(id, queue)

  override fun changed(change: QueueChange) {
    path = path.changedBy(change, queue, open.shown)
  }
}

private fun OpenQueue.nearestShown(leaving: Leaving, rest: PathQueue): TabState? {
  val goneOrHidden = items.map { it.id }.filterNotTo(HashSet(), rest::shows)
  return nearestLeft(Leaving(goneOrHidden, leaving.forward)) ?: nearestLeft(leaving)
}

internal fun List<TabState>.toPathQueue(hidden: NotG? = null) = PathQueue(
  map { PathItem(it.id, it.head, isSource = !it.kind.isKept, hidden = hidden != null && it in hidden) },
)

private fun PathBase.isRunWithoutPostsIn(queue: PathQueue): Boolean =
  this is PathBase.Run && ids.none(queue::shows)

private fun QueuePath.standsOnTheRunsClosedLastPost(queue: PathQueue): Boolean =
  base is PathBase.Run && shown !in queue

private fun QueuePath.standingOn(item: TabId, queue: PathQueue): QueuePath =
  if (standsOnTheRunsClosedLastPost(queue)) placeChosen(item, PathBase.Queue) else this

private fun QueuePath.searchLeftFor(next: QueuePath, queue: PathQueue): TabId? {
  val outward = finds.outward(here.spot).toList()
  val returnsAt = outward.indexOf(next.here.spot)
  return outward.take(maxOf(returnsAt, 0)).lastOrNull { queue.isSource(it.id) }?.id
}

private fun QueuePath.arrivedAt(tab: TabState, arrival: Arrival, queue: PathQueue): QueuePath {
  val isOpenedAgain = arrival == Arrival.Reopened && tab.openedFrom != null
  val isFind = arrival == Arrival.Opened || arrival == Arrival.Jumped || isOpenedAgain
  val leavesRun = base is PathBase.Run && base.positionOf(tab.id) == null
  val leavesSource = base is PathBase.Source && base.head != tab.head
  return when {
    shown == tab.id || standsOnTheRunsClosedLastPost(queue) -> this
    isFind || leavesRun -> opened(tab.id, queue)
    leavesSource -> placeChosen(tab.id, PathBase.Queue)
    else -> placeChosen(tab.id)
  }
}

internal inline fun <reified Left : PathBase> QueuePath.leaving(active: TabId): QueuePath =
  if (base is Left) placeChosen(active, PathBase.Queue) else this

private fun QueuePath.changedBy(change: QueueChange, queue: PathQueue, active: TabId): QueuePath = when (change) {
  is QueueChange.OfWayBack -> this
  is QueueChange.RunStarted -> placeChosen(change.first, PathBase.Run(change.ids))
  QueueChange.RunEnded -> leaving<PathBase.Run>(active)
  is QueueChange.FindChosen -> standingOn(active, queue).findChosen(change, queue)
  is QueueChange.SourceEntered -> placeChosen(active, PathBase.Source(change.source))
  QueueChange.SourceExited -> leaving<PathBase.Source>(active)
  is QueueChange.Kept -> kept(change.id, queue)
  is QueueChange.KeptAnew -> undecided(change.id)
  is QueueChange.OpenedForLater -> openedForLater(change.id, queue)
  QueueChange.MovedOnToTheEnd -> movedOnToTheEnd()
  is QueueChange.Reopened -> reopened(change.newIds, change.shown)
  QueueChange.Cleared -> QueuePath(PathBase.Queue, active)
}
