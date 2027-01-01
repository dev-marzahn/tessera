package dev.marzahn.sankaku.tabs

internal fun QueuePath.findChosen(change: QueueChange.FindChosen, queue: PathQueue): QueuePath {
  val path = withFindsInOrder(change.listed)
  return when (val then = change.then) {
    is AfterFind.BaseGoesOn -> path.onThisBase(change.id, queue, then.start)
    AfterFind.RunEnds -> path.leaving<PathBase.Run>(shown).onThisBase(change.id, queue)
    is AfterFind.RunStarts ->
      path.choiceOf(change.id, queue)?.startingRun(PathBase.Run(then.ids), then.start) ?: this
  }
}

private fun QueuePath.onThisBase(find: TabId, queue: PathQueue, start: RunStart? = null): QueuePath =
  choiceOf(find, queue)?.onThisBase(start) ?: this

internal fun PathNow.leadsToTheBase(id: TabId): Boolean =
  path.choiceOf(id, queue)?.itemIn(path.baseOrder(queue)) != null

internal fun QueuePath.toComeOnAnyBase(queue: PathQueue): List<FindToCome> {
  val onceTheBaseIsLeft = if (base == PathBase.Queue) emptyList() else placeChosen(shown, PathBase.Queue).toCome(queue)
  return (toCome(queue) + onceTheBaseIsLeft).distinctBy { it.id }.filter { it.id != shown }
}

private fun QueuePath.withFindsInOrder(listed: List<TabId>): QueuePath {
  val order = listed.withIndex().associate { (at, id) -> id to at }
  val isListed = { find: Find -> find.isToCome && find.id in order }
  val inOrder = finds.all.filter(isListed).sortedBy { order[it.id] }.iterator()
  return copy(finds = Finds(finds.all.map { if (isListed(it)) inOrder.next() else it }))
}

private fun Finds.hungOn(chosen: Spot): Finds {
  val leadToIt = outward(chosen).toSet()
  return Finds(all.map { if (it.on == Spot(chosen.id) && it.spot !in leadToIt) it.copy(on = chosen) else it })
}

private fun QueuePath.choiceOf(id: TabId, queue: PathQueue): FindChoice? =
  finds.all.firstOrNull { it.isToCome && it.id == id }?.let { FindChoice(this, queue, it) }

private class FindChoice(private val path: QueuePath, private val queue: PathQueue, private val find: Find) {
  private val finds = path.finds
  private val root = generateSequence(find) { finds[it.on] }.last()

  fun onThisBase(start: RunStart?): QueuePath {
    val order = path.baseOrder(queue)
    val item = itemIn(order)
    return when {
      item != null -> path.showing(item)
      path.base is PathBase.Source -> path.placeChosen(path.shown, PathBase.Queue).onThisBase(find.id, queue)
      start != null && order.positionOf(start.post) != null -> path.showingAt(start)
      else -> path.showingBefore(path.here.baseItem)
    }
  }

  fun startingRun(run: PathBase.Run, start: RunStart): QueuePath {
    val started = path.placeChosen(start.post, run)
    val findLeftWithThePlace = started.finds[find.spot] == null
    return (if (findLeftWithThePlace) started.copy(finds = started.finds + find) else started).showingAt(start)
  }

  fun itemIn(order: BaseOrder): TabId? {
    if (root.kind != FindKind.ForLater) return root.on.id.takeIf { order.positionOf(it) != null }
    val toCome = finds.all.filter { it.isToCome }.mapTo(HashSet()) { it.id }
    return order.all().lastOrNull { it.head == root.on.id && it.id !in toCome }?.id
  }

  private fun QueuePath.showingAt(start: RunStart): QueuePath =
    if (start.comesNext) showingBefore(start.post) else showing(start.post)

  private fun QueuePath.showing(baseItem: TabId): QueuePath {
    val chosen = Visit(steps + 1, find.spot, baseItem)
    return copy(
      trail = trail.take(position + 1) + chosen,
      position = position + 1,
      finds = finds.hungOn(chosen.spot).shown(chosen),
      history = historyFromHere,
      steps = steps + 1,
    )
  }

  private fun QueuePath.showingBefore(baseItem: TabId): QueuePath {
    val shown = showing(baseItem)
    val ahead = (othersFoundThere() + Spot(baseItem)).mapIndexed { at, spot ->
      Visit(shown.steps + 1 + at, spot, baseItem)
    }
    return shown.copy(trail = shown.trail + ahead, steps = shown.steps + ahead.size)
  }

  private fun othersFoundThere(): List<Spot> {
    val item = itemIn(QueueOrder(queue, path.gone)) ?: return emptyList()
    val inTheQueue = path.placeChosen(item, PathBase.Queue).showing(item)
    return PathWalk(inTheQueue, queue).landings().map { it.visit.spot }.takeWhile { it.find != null }.toList()
  }
}
