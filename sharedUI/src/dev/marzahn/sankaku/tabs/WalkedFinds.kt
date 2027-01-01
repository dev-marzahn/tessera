package dev.marzahn.sankaku.tabs

internal class WalkedFinds(private val path: QueuePath, queue: PathQueue) : FindIndex {
  final override val byKey: Map<Int, Find>
    field = path.finds.all.associateByTo(LinkedHashMap()) { it.key }
  private val foundOn = keysBy({ it.on.id }) { it.kind != FindKind.ForLater }
  private val waiting = keysBy({ it.on.id }) { it.kind == FindKind.ForLater }
  private val toCome = keysBy({ it.id }) { it.isToCome }
  private val visible = toCome.keys.filterTo(HashSet(), queue::shows)

  val all: List<Find> get() = byKey.values.toList()

  private fun keysBy(id: (Find) -> TabId, isMeant: (Find) -> Boolean): Map<TabId, List<Int>> =
    path.finds.all.filter(isMeant).groupBy(id) { it.key }

  fun show(visit: Visit): Find? {
    val shown = toCome[visit.id].orEmpty().map(byKey::getValue).filter { it.isToCome }
    shown.forEach { byKey[it.key] = it.copy(shownAt = visit.step) }
    return shown.firstOrNull()
  }

  fun firstFoundOn(spot: Spot, searched: MutableSet<TabId> = HashSet()): Spot? {
    if (!searched.add(spot.id)) return null
    return foundOn.firstAt(spot) { find ->
      if (comesUp(find)) {
        comeUpFrom(spot, find)
      } else {
        firstFoundOn(find.spot, searched) ?: firstWaitingFor(find.spot, searched)
      }
    }
  }

  fun firstWaitingFor(source: Spot): Spot? = firstWaitingFor(source, HashSet())

  private fun firstWaitingFor(source: Spot, searched: MutableSet<TabId>): Spot? {
    val isBase = source.find == null
    return waiting.firstAt(source) { find ->
      when {
        isBase != (find.on.find == null) || (isBase && !path.bringsUp(find)) -> null
        comesUp(find) -> comeUpFrom(source, find)
        else -> firstFoundOn(find.spot, searched)
      }
    }
  }

  private inline fun Map<TabId, List<Int>>.firstAt(spot: Spot, landing: (Find) -> Spot?): Spot? =
    this[spot.id]?.firstNotNullOfOrNull { landing(byKey.getValue(it)) }

  fun firstLeftBehind(order: BaseOrder): Spot? {
    val left = byKey.values.filter { find ->
      val isOnBase = find.kind != FindKind.ForLater && order.positionOf(rootOf(find)) != null
      comesUp(find) && (isOnBase || path.bringsUp(find))
    }
    val root = left.map(::rootOf).minWithOrNull(compareBy(nullsLast()) { order.positionOf(it) }) ?: return null
    val keys = left.mapTo(HashSet()) { it.key }
    return firstFoundOn(Spot(root))?.takeIf { it.find in keys } ?: left.first { rootOf(it) == root }.spot
  }

  private fun comesUp(find: Find) = find.isToCome && find.id in visible

  private fun comeUpFrom(spot: Spot, find: Find): Spot {
    val isFoundOnItself = outward(spot).any { it.find == find.key }
    if (!isFoundOnItself) byKey[find.key] = find.movedTo(spot)
    return find.spot
  }

  private fun rootOf(find: Find): TabId = generateSequence(find) { this[it.on] }.last().baseItem
}
