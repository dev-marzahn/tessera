package dev.marzahn.sankaku.tabs

internal sealed interface PathBack {
  data class GoesTo(val path: QueuePath) : PathBack

  data object EndsRun : PathBack

  data object HasNowhereToGo : PathBack
}

internal fun QueuePath.back(queue: PathQueue): PathBack {
  if (base is PathBase.Run && here.spot.find == null) return PathBack.EndsRun
  val path = steppedBack(queue)?.let { it.copy(swipedPast = swipedPast - it.shown) }
  return if (path == null) PathBack.HasNowhereToGo else PathBack.GoesTo(path)
}

private fun QueuePath.steppedBack(queue: PathQueue): QueuePath? {
  val visits = trail.associateBy { it.step }
  val last = history.indexOfLast { step -> visits[step]?.let { isAnotherItem(it, queue) } == true }
  if (last < 0) return null
  val target = visits.getValue(history[last])
  val earlier = history.take(last)
  val path = if (here.step in earlier) this else withoutTheStepTo(target)
  return path.standingAt(target).copy(finds = path.finds.shown(target), history = earlier)
}

private fun QueuePath.withoutTheStepTo(target: Visit): QueuePath {
  val opened = finds.all.filter { it.isOpened && it.shownAt == here.step }.mapTo(HashSet()) { it.key }
  val rest = if (target in retraced) retraced else retraced.dropWhile { it.spot == target.spot }
  return copy(
    trail = if (opened.isNotEmpty() || retraced.isEmpty()) trail.take(position) + rest else trail,
    finds = finds.left(opened).toComeAgain(here.step),
  )
}

internal fun QueuePath.standingAt(visit: Visit): QueuePath {
  val at = trail.indexOf(visit)
  val nextPlace = (at + 1..trail.lastIndex).firstOrNull { trail[it].placeChosenAt != null } ?: trail.size
  return copy(trail = trail.take(nextPlace), position = at)
}
