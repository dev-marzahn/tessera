package dev.marzahn.sankaku.tabs

internal class WalkedBase(path: QueuePath, queue: PathQueue, order: BaseOrder = path.baseOrder(queue)) {
  private val start = path.trail.last().baseItem
  private val unread = order.after(start).iterator()
  private val read = ArrayList<PathItem>()
  private val searchedTo = HashMap<TabId, Int>()
  private val passedOver = path.goneThrough().toHashSet()
  private var next = 0

  var item: TabId = start
    private set

  var head: TabId = path.headOf(start, queue)
    private set

  fun passOver(id: TabId) {
    passedOver += id
  }

  fun isAhead(item: PathItem): Boolean = !item.hidden && item.id !in passedOver

  fun hasMoreFrom(head: TabId): Boolean {
    var index = maxOf(next, searchedTo[head] ?: 0)
    while (itemAt(index)?.let { it.head == head && isAhead(it) } == false) index++
    searchedTo[head] = index
    return index < read.size
  }

  fun goOn(landingAt: (PathItem) -> Spot?): Spot? {
    while (true) {
      val passed = itemAt(next) ?: return null
      next++
      val landing = landingAt(passed)
      if (landing != null) {
        item = passed.id
        head = passed.head
        return landing
      }
    }
  }

  private fun itemAt(index: Int): PathItem? {
    while (read.size <= index && unread.hasNext()) read += unread.next()
    return read.getOrNull(index)
  }
}
