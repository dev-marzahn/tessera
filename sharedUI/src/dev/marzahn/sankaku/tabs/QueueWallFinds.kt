package dev.marzahn.sankaku.tabs

internal class FindPlace(val number: Int, val onAFind: Boolean, val runStart: RunStart?)

internal sealed interface WallFind : WallItem {
  val place: FindPlace
}

internal class WallFoundPost(val tile: WallTile, override val place: FindPlace) : WallFind, WallItem by tile

internal class WallSearchToCome(override val tab: TabState, override val place: FindPlace, next: String) : WallFind {
  override val key: String = "to-come-${tab.id.value}"
  override val spoken: String = "${tab.title}, search, $next"
  override val current: Boolean get() = false
}

internal fun List<WallBlock>.findsInOrder(): List<TabId> =
  flatMap { it.tiles }.filterIsInstance<WallFind>().sortedBy { it.place.number }.map { it.tab.id }

internal fun PathNow.staysListed(): Set<TabId> =
  if (path.base is PathBase.Run) path.shownOrReturnedTo() else emptySet()

internal class WallFinds(private val now: PathNow, private val index: QueueIndex) {
  fun putInto(drafts: List<WallDraft>, run: Set<TabId>?, facts: WallFacts): List<WallBlock> {
    val toCome = now.path.toComeOnAnyBase(now.queue)
    if (toCome.isEmpty()) return drafts.map { it.finished(it.tiles) }
    val listed = ListedItems(drafts, withSources = run == null)
    val placed = PlacedFinds(FindAnchors(toCome, listed, now).placed())
    val page = drafts.map(placed::itemsIn)
    val runPosts = run?.let { RunPosts(it, page.flatten(), placed, listed) }
    val finds = placed.inSwipeOrder.withIndex().associate { (at, find) ->
      val place = FindPlace(at + 1, onAFind = find.anchor in placed, runStart = runPosts?.startFor(find))
      val next = listOfNotNull("next", "${place.number} of ${placed.inSwipeOrder.size}", foundWords(find))
      find.id to facts.found(checkNotNull(index.tabOf(find.id)), place, next.joinToString(", "))
    }
    val staysListed = now.staysListed()
    return drafts.zip(page).mapNotNull { (draft, ids) ->
      val tiles = draft.tiles.associateBy { it.tab.id }
      val isAFind = draft.source in finds
      val standsAlone = draft.source != null && !isAFind && (run == null || draft.source in staysListed)
      if (ids.isEmpty() && !standsAlone) return@mapNotNull null
      draft.finished(ids.map { finds[it] ?: tiles.getValue(it) }, isAFind)
    }
  }

  private fun foundWords(placed: PlacedFind): String? {
    val title = index.tabOf(placed.anchor)?.title ?: return null
    return when (placed.anchor) {
      placed.find.afterPostsOf, placed.find.waitsFor -> "after the posts of $title"
      in placed.find.foundOn -> "found on $title"
      else -> null
    }
  }

  private fun WallFacts.found(tab: TabState, place: FindPlace, next: String): WallFind {
    if (!tab.kind.isKept) return WallSearchToCome(tab, place, next)
    val source = tab.closedSource?.let { closedSourceName(it, tab.tagNames) } ?: index.sourceOf(tab)?.title
    val row = QueueRow.Item(tab, position = 0, indented = true, isAdult(tab, known.postOf(tab)), source)
    return WallFoundPost(tile(row, next), place)
  }
}

private class ListedItems(drafts: List<WallDraft>, withSources: Boolean) {
  private val tilesByHead = drafts.flatMap { it.tilesByHead().entries }.associate { it.toPair() }
  private val ids = tilesByHead.values.flatten().toHashSet().apply {
    if (withSources) drafts.mapNotNullTo(this) { it.source }
  }

  operator fun contains(id: TabId): Boolean = id in ids

  fun hasBlockOf(head: TabId): Boolean = head in tilesByHead

  fun tilesOf(head: TabId): List<TabId> = tilesByHead[head].orEmpty()
}

private class PlacedFind(val find: FindToCome, val anchor: TabId, val atTheEnd: Boolean) {
  val id: TabId get() = find.id
}

private class FindAnchors(
  private val toCome: List<FindToCome>,
  private val listed: ListedItems,
  private val now: PathNow,
) {
  private val finds = toCome.associateBy { it.id }
  private val order by lazy { QueueOrder(now.queue, now.path.gone) }
  private val anchors = HashMap<TabId, TabId?>()
  private val resolving = HashSet<TabId>()

  fun placed(): List<PlacedFind> = toCome.mapNotNull { find ->
    anchorOf(find)?.let { PlacedFind(find, it, atTheEnd = it == find.afterPostsOf || isABlockOnly(it)) }
  }

  private fun isABlockOnly(id: TabId): Boolean = id !in listed && listed.hasBlockOf(id)

  private fun anchorOf(find: FindToCome): TabId? {
    if (find.id !in anchors) {
      resolving += find.id
      anchors[find.id] = find.foundOn.firstOrNull(::holdsFinds)
        ?: find.afterPostsOf?.takeIf(listed::hasBlockOf)
        ?: find.foundOn.last().takeUnless(now.queue::shows)?.let(::standInFor)
        ?: find.waitsFor?.takeIf(listed::hasBlockOf)
      resolving -= find.id
    }
    return anchors[find.id]
  }

  private fun holdsFinds(id: TabId): Boolean =
    id !in resolving && (id in listed || finds[id]?.let(::anchorOf) != null)

  private fun standInFor(hidden: TabId): TabId? {
    val beside = (order.before(hidden) + order.after(hidden)).firstOrNull { it.id in listed && it.id !in finds }
    return beside?.id ?: hidden.takeIf(listed::hasBlockOf)
  }
}

private class PlacedFinds(val inSwipeOrder: List<PlacedFind>) {
  private val byId = inSwipeOrder.associateBy { it.id }
  private val byAnchor = inSwipeOrder.groupBy { it.anchor }

  operator fun contains(id: TabId?): Boolean = id in byId

  fun outermost(find: PlacedFind): PlacedFind = generateSequence(find) { byId[it.anchor] }.last()

  fun itemsIn(draft: WallDraft): List<TabId> = buildList {
    fun addFindsOf(anchor: TabId?, atTheEnd: Boolean) {
      for (find in byAnchor[anchor].orEmpty().filter { it.atTheEnd == atTheEnd }) {
        add(find.id)
        addFindsOf(find.id, atTheEnd = false)
        addFindsOf(find.id, atTheEnd = true)
      }
    }
    if (draft.source !in byId) addFindsOf(draft.source, atTheEnd = false)
    for ((head, tiles) in draft.tilesByHead()) {
      for (tile in tiles.filterNot(byId::containsKey)) {
        add(tile)
        addFindsOf(tile, atTheEnd = false)
      }
      if (head !in byId) addFindsOf(head, atTheEnd = true)
    }
  }
}

private class RunPosts(
  private val run: Set<TabId>,
  page: List<TabId>,
  private val finds: PlacedFinds,
  private val listed: ListedItems,
) {
  private val last = page.lastOrNull(::isAPost)
  private val nextAfter = buildMap {
    var next: TabId? = null
    for (id in page.asReversed()) if (isAPost(id)) next = id else next?.let { put(id, it) }
  }

  private fun isAPost(id: TabId): Boolean = id in run && id !in finds

  fun startFor(find: PlacedFind): RunStart? {
    val outermost = finds.outermost(find)
    val standsAfter = if (outermost.atTheEnd) listed.tilesOf(outermost.anchor) else listOf(outermost.anchor)
    return standsAfter.lastOrNull(::isAPost)?.let { RunStart(it) }
      ?: nextAfter[outermost.id]?.let { RunStart(it, comesNext = true) }
      ?: (last ?: find.id.takeIf { it in run })?.let { RunStart(it) }
      ?: run.firstOrNull()?.let { RunStart(it, comesNext = true) }
  }
}

private fun WallDraft.tilesByHead(): Map<TabId, List<TabId>> =
  if (source == null) tiles.groupBy({ it.tab.head }) { it.tab.id } else mapOf(source to tiles.map { it.tab.id })
