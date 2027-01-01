package dev.marzahn.sankaku.tabs

internal class WayBackMoves(
  private val queue: OpenQueue,
  private val run: () -> KeptRun?,
  private val viewed: (TabState) -> Boolean,
  isJustOpened: (TabState) -> Boolean,
  private val jumps: JumpHistory,
  private val wayBackPath: WayBackPath,
) : QueueMoves {
  private val stepsBack = StepsBack(jumps, queue, isJustOpened)

  override fun step(forward: Boolean): Step? {
    val all = queue.items
    val at = queue.at
    val run = run()
    val wayOut = if (run == null && forward) wayBackPath.wayOutOfBlock(all, at, targets = all) else null
    val landing = when {
      run != null -> run.landing(RunQueue(all, viewed = viewed), queue.shown, forward)
      wayOut != null -> wayOut.to
      else -> all.getOrNull(at + if (forward) 1 else -1)
    }
    return landing?.let { stepOnto(it, forward).copy(doneWith = wayOut?.opener) }
  }

  override fun stepOnto(landing: TabState, forward: Boolean): Step {
    val from = queue.items[queue.at]
    val run = run()
    val arrival = if (run != null && !landing.kind.isKept) Arrival.Back else Arrival.GoTo
    return Step(landing, arrival, movesOn = forward) { stepsBack.moved(from, landing, run) }
  }

  override fun returnStep(tab: TabState): Step? = stepsBack.returnStep(tab)

  override fun stepBack(): Step? {
    val from = queue.items[queue.at]
    val step = step(forward = false)
    return if (step == null || from.id == run()?.current) {
      step
    } else {
      Step(step.landing, step.arrival) { stepsBack.withdrawStepBack(from, step.landing) }
    }
  }

  override fun shown(tab: TabState, arrival: Arrival): KeptRun? {
    when (arrival) {
      Arrival.Jumped, Arrival.ChosenRow -> stepsBack.jumped(queue.shown, tab.id)
      Arrival.Activated -> jumps.forgetInto(listOf(tab.id))
      else -> Unit
    }
    wayBackPath.reached(tab.id)
    return run()?.arrivedAt(tab, queue.shown, arrival)
  }

  override fun left(leaving: Leaving): Departure {
    val (closing, rest) = queue.items.partition { it.id in leaving.gone }
    val runAfterwards = run().after(rest)
    val departure = when {
      queue.shown !in leaving.gone -> Departure(runAfterwards)
      leaving.backTo != null -> Departure(
        run = runAfterwards,
        step = Step(leaving.backTo, Arrival.Back),
        wayBack = wayBackPath.wayBackTo(leaving.backTo, from = queue.items[queue.at]),
      )
      else -> shownLeft(leaving, runAfterwards)
    }
    wayBackPath.bridgeClosed(closing, rest)
    return departure
  }

  private fun shownLeft(leaving: Leaving, runAfterwards: RunAfterwards): Departure {
    val shown = queue.items[queue.at]
    val run = run()
    val inRun = run?.landing(RunQueue(queue.items, leaving.gone, viewed), shown.id, leaving.forward)
    val showsItsEnd = inRun == null && run?.contains(shown.id) == true
    val landing = inRun ?: queue.landingAfter(leaving, wayBackPath)
    val runGoingOn = run.takeIf { runAfterwards == RunAfterwards.GoesOn && !showsItsEnd }
    val handedOver = landing?.let { stepsBack.handedOver(shown, it, leaving.gone, runGoingOn) }
    return Departure(
      run = if (showsItsEnd) RunAfterwards.ShowsItsEnd else runAfterwards,
      step = landing?.let { Step(it, Arrival.Back) { handedOver?.let(jumps::remember) } },
      wayBack = landing?.let { wayBackPath.wayBackTo(it, from = shown) },
      handedOver = handedOver,
    )
  }

  override fun hasLeft(source: TabId): Boolean = wayBackPath.isOutside(source, queue.shown, queue)

  override fun nextLeaves(source: TabId): Boolean =
    step(forward = true)?.let { wayBackPath.isOutside(source, it.landing.id, queue) } ?: true

  override fun isDecided(id: TabId): Boolean = true

  override fun changed(change: QueueChange) {
    when (change) {
      is QueueChange.OfWayBack -> wayBackPath.changedBy(change, queue.items)
      is QueueChange.Reopened -> {
        wayBackPath.renamed(change.newIds)
        jumps.renamed(change.newIds)
        change.closed.handedOver?.let(jumps::withdraw)
      }
      else -> Unit
    }
  }
}

private fun KeptRun.arrivedAt(tab: TabState, from: TabId, arrival: Arrival): KeptRun = when (arrival) {
  Arrival.Opened, Arrival.Jumped, Arrival.ChosenRow -> opened(tab, from)
  Arrival.Returned, Arrival.Reopened -> shownAgain(tab, from)
  Arrival.Back, Arrival.Activated, Arrival.GoTo -> shown(tab, from)
}

private fun KeptRun?.after(rest: List<TabState>): RunAfterwards =
  if (this != null && survivors(rest).isEmpty()) RunAfterwards.Ends else RunAfterwards.GoesOn

private fun OpenQueue.landingAfter(leaving: Leaving, wayBackPath: WayBackPath): TabState? {
  val from = items[at]
  val standing = items.filter { it.id !in leaving.gone || it === from }
  val wayOut = wayBackPath.wayOutOfBlock(standing, standing.indexOf(from), targets = standing - from)
  return wayOut?.to.takeIf { leaving.forward } ?: nearestLeft(leaving)
}

private fun WayBackPath.wayBackTo(landing: TabState, from: TabState): TabId? =
  landing.id.takeIf { it == this[from.head] }

private fun WayBackPath.isOutside(source: TabId, item: TabId, queue: OpenQueue): Boolean {
  val all = queue.items
  val end = all.indexOfLast { it.id == source || it.block == source }
  val isPastTheBlock = end < 0 || queue.index.indexOf(item) > end
  return isPastTheBlock && !returnsToBlock(all, item, source)
}

private fun WayBackPath.changedBy(change: QueueChange.OfWayBack, all: List<TabState>) {
  when (change) {
    is QueueChange.SearchReturnsTo -> record(change.search, change.item)
    is QueueChange.ReopenedSearchReturnsTo -> if (this[change.search] == null) record(change.search, change.item)
    is QueueChange.WentToSource ->
      if (!returnsToBlock(all, change.from, change.source)) record(change.source, change.from)
    is QueueChange.WayBackForgotten -> forget(change.search)
  }
}

private fun WayBackPath.wayOutOfBlock(all: List<TabState>, at: Int, targets: List<TabState>): LaterOpens.WayOut? =
  if (at == blockEnd(all, at)) wayOut(all, at, targets) else null
