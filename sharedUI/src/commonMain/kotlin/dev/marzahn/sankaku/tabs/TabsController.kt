package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.Feed
import dev.marzahn.sankaku.api.dto.TagSuggestion
import dev.marzahn.sankaku.api.dto.TagType
import dev.marzahn.sankaku.bestEffort
import dev.marzahn.sankaku.data.BookSearch
import dev.marzahn.sankaku.data.GridPlace
import dev.marzahn.sankaku.data.PostTitle
import dev.marzahn.sankaku.data.SearchTags
import dev.marzahn.sankaku.existingPosition
import dev.marzahn.sankaku.isLone
import dev.marzahn.sankaku.platformIsTouch
import dev.marzahn.sankaku.queue.FeedItems
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.queue.SessionClock
import dev.marzahn.sankaku.queue.SessionId
import dev.marzahn.sankaku.queue.SourceKey
import dev.marzahn.sankaku.ui.components.CLOSE_LABEL
import dev.marzahn.sankaku.ui.components.ShortSource
import kotlin.coroutines.CoroutineContext
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okio.ByteString
import kotlinx.datetime.TimeZone
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime

internal fun loneAtLaunch(saved: List<SavedTab>, newId: () -> String = { Uuid.random().toString() }): List<SavedTab> {
  fun searchOf(route: Route?) = (route as? Route.Grid)?.let { SourceKey.of(it.tags) ?: it.tags }
  val searches = saved.filter { it.routes.last() is Route.Grid }.mapTo(mutableSetOf()) { searchOf(it.routes.last()) }
  val heads = mutableMapOf<String, String>()
  val lone = saved.flatMap { tab ->
    val post = tab.routes.last() as? Route.Post
    if (post == null || tab.routes.size == 1) return@flatMap listOf(tab)
    val under = tab.routes[tab.routes.lastIndex - 1] as? Route.Grid
    val keep = under != null && under.at == null && searches.add(searchOf(under))
    if (!keep) return@flatMap listOf(tab.copy(routes = listOf(post)))
    val grid = tab.copy(id = newId(), routes = tab.routes.dropLast(1), kind = queueKind(under), keptAt = null)
    val block = tab.block ?: grid.id
    heads[tab.id] = block
    listOf(grid, tab.copy(routes = listOf(post), block = block))
  }
  return lone.map { tab -> tab.block?.let(heads::get)?.let { tab.copy(block = it) } ?: tab }
}

internal fun tabTitle(
  top: Route?,
  loaded: String? = null,
  names: TagNameLookup = NoTagNames,
  touch: Boolean = platformIsTouch,
): String = when (top) {
  is Route.Grid -> sourceTitle(top.tags, names)
  is Route.Post -> top.label ?: loaded ?: PostTitle.UNTITLED
  is Route.Books -> booksTitle(top.tags, names)
  is Route.BookSeries -> top.title.ifBlank { BOOKS_TITLE }
  is Route.Book -> top.title?.takeIf { it.isNotBlank() } ?: BOOK_TITLE
  null -> if (touch) "Item" else "Tab"
}

internal fun shortTitle(
  top: Route?,
  names: TagNameLookup = NoTagNames,
  prefix: String = "",
): ShortSource? = when (top) {
  is Route.Grid -> ShortSource.of(sourceTitleTags(top.tags, names), prefix)
  is Route.Books -> ShortSource.of(sourceTitleTags(booksContent(top.tags), names), "$prefix$BOOKS_TITLE · ")
  else -> null
}

internal const val SETTINGS_TITLE = "Settings"

internal const val BOOKS_TITLE = "Books"

internal const val BOOK_TITLE = "Book"

internal fun booksTitle(tags: List<String>, names: TagNameLookup = NoTagNames): String {
  val content = booksContent(tags)
  return if (content.isEmpty()) BOOKS_TITLE else "$BOOKS_TITLE · ${sourceTitle(content, names)}"
}

private fun booksContent(tags: List<String>): List<String> =
  tags.filterNot { SearchTags.isFilter(it) || it.equals(BookSearch.ENGLISH, ignoreCase = true) }

internal fun batchTitle(size: Int, touch: Boolean = platformIsTouch): String =
  if (touch) "$size items" else "$size tabs"

internal fun countedItems(tabs: List<TabState>): Int = tabs.count { it.kind != QueueKind.Feed }

internal fun countedPosition(tabs: List<TabState>, index: Int): Int =
  tabs.subList(0, (index + 1).coerceIn(0, tabs.size)).count { it.kind != QueueKind.Feed }

internal fun headsKeptPosts(kind: QueueKind): Boolean = kind == QueueKind.Source || kind == QueueKind.Feed

internal fun closeLabel(tab: TabState, keptStay: Int): String =
  if (keptStay > 0 && headsKeptPosts(tab.kind)) "Close ${tab.title}${keptStaySuffix(keptStay)}" else CLOSE_LABEL

internal fun closedBlockTitle(source: List<String>, names: TagNameLookup = NoTagNames): String =
  "from ${closedSourceName(source, names)}"

internal fun closedSourceName(source: List<String>, names: TagNameLookup = NoTagNames): String =
  "${tabTitle(searchSource(source), names = names)} (closed)"

internal fun tabIsUntitled(top: Route?, loaded: String? = null): Boolean =
  top is Route.Post && top.label == null && loaded == null

class TabsBackground(val scope: CoroutineScope, val snapshotThread: CoroutineContext)

class TabsController(
  private val store: TabStateStore = TabStateStore.None,
  background: TabsBackground? = null,
  private val clock: Clock = Clock.System,
  knownTags: StateFlow<Map<String, TagSuggestion>>? = null,
  private val history: QueueHistory = QueueHistory(),
  private val zone: () -> TimeZone = TimeZoneContext.System::currentTimeZone,
) {
  private var known by mutableStateOf(knownTags?.value.orEmpty())

  internal val tagNames: TagNameLookup = { key -> known[key]?.displayName }

  internal val tagType: (String) -> TagType? = { key -> known[key]?.category }

  private val _tabs: MutableStateFlow<List<TabState>>
  private val _active: MutableStateFlow<TabId>

  val sessions: SessionClock

  private val jumps = JumpHistory()

  private val stepsBack = StepsBack(jumps, { _tabs.value }, ::openerOf, ::inKeptRun) {
    show(it, Arrival.Back, KeptRun::shownAgain)
  }

  private val _closed = MutableStateFlow<List<ClosedTab>>(emptyList())

  private val revisions = MutableStateFlow(0L)

  internal val revision: StateFlow<Long> = revisions.asStateFlow()

  private val tagNamesRevisions = MutableStateFlow(0L)

  internal val tagNamesRevision: StateFlow<Long> = tagNamesRevisions.asStateFlow()

  private fun markDirty() {
    revisions.update { it + 1 }
  }

  private inline fun <T> mutate(action: () -> T): T {
    val result = action()
    markDirty()
    return result
  }

  private var keptRun by mutableStateOf<KeptRun?>(null)

  private val droppedFrom = mutableStateMapOf<TabId, Set<TabId>>()

  private var justOpened by mutableStateOf<TabId?>(null)

  private val laterOpens = LaterOpens()

  internal val wayBackPath = WayBackPath(laterOpens)

  private val liveTabs = LinkedHashSet<TabState>()

  internal val liveTabCount: Int get() = liveTabs.size

  private val shownKeptPosts = LinkedHashSet<TabState>()

  private val _evicted = MutableSharedFlow<TabId>(
    extraBufferCapacity = 64,
    onBufferOverflow = BufferOverflow.DROP_OLDEST,
  )

  val evicted: SharedFlow<TabId> = _evicted.asSharedFlow()

  fun startKeptRun(ids: List<TabId>, at: TabId, endCard: TabId? = null) {
    if (ids.isEmpty()) return
    val members = ids.toSet()
    val later = _tabs.value.asSequence().filter { it.later && it.id in members }.map { it.id }.toSet()
    keptRun = KeptRun(KeptRunKind.Kept, ids, at, clock.now(), decided = later, endCard = endCard)
    activate(at)
  }

  fun startUnseenRun(ids: List<TabId>, at: TabId? = null) =
    startFilteredRun(KeptRunKind.Unseen, ids, at, endCard = null)

  fun startLaterRun(ids: List<TabId>, at: TabId? = null, endCard: TabId? = null) =
    startFilteredRun(KeptRunKind.Later, ids, at, endCard)

  private fun startFilteredRun(kind: KeptRunKind, ids: List<TabId>, at: TabId?, endCard: TabId?) {
    val first = at?.takeIf { it in ids } ?: ids.firstOrNull() ?: return
    keptRun = KeptRun(kind, ids, first, clock.now(), endCard = endCard)
    activate(first)
  }

  fun endKeptRun() {
    keptRun = null
    syncLiveTabs()
  }

  fun runEndCard(open: List<TabState> = _tabs.value): TabId? =
    keptRun?.endCard?.takeIf { over -> open.any { it.id == over } }

  fun backLeavesTheRun(id: TabId): Boolean = liveRun?.current == id && tabOf(id)?.backStackSize == 1

  fun runEndCardBehind(id: TabId, open: List<TabState> = _tabs.value): TabId? =
    runEndCard(open)?.takeIf { backLeavesTheRun(id) }

  fun keptRunKind(): KeptRunKind? = keptRun?.takeIf { it.over || _active.value == it.current }?.kind

  fun runProgress(): RunProgress? {
    val run = liveRun?.takeIf { it.current == _active.value } ?: return null
    val at = run.ids.indexOf(_active.value)
    if (at < 0) return null
    return RunProgress(at + 1, KeptProgress(run.decided.size, run.ids.size))
  }

  fun keptTally(): KeptTally? {
    val run = keptRun?.takeIf { it.over || _active.value == it.current } ?: return null
    return KeptTally(run.kind, run.decided.size, run.dropped.values.toList(), runLater(run))
  }

  private fun runLater(run: KeptRun): Int {
    val ids = run.ids.toSet()
    return _tabs.value.count { it.id in ids && it.later }
  }

  fun blockPlace(tabs: List<TabState>, index: Int): BlockPlace? =
    queueIndexFor(tabs).placeAt(index) { droppedFrom[it]?.size ?: 0 }

  internal fun blockPlace(index: Int): BlockPlace? = blockPlace(_tabs.value, index)

  private fun movedOnFrom(tab: TabState) {
    tab.markMovedThrough()
    if (!tab.kind.isKept) return
    tab.markLater()
    keptRun?.takeIf { !it.over && tab.id in it }?.let { keptRun = it.copy(decided = it.decided + tab.id) }
  }

  fun movedOn() {
    movedOnFrom(activeTab)
  }

  private fun dropped(tab: TabState) {
    if (!tab.kind.isKept) return
    tab.block?.let { block -> droppedFrom[block] = droppedFrom[block].orEmpty() + tab.id }
    keptRun?.takeIf { !it.over && tab.id in it }?.let {
      keptRun = it.copy(decided = it.decided + tab.id, dropped = it.dropped + (tab.id to (tab.top as? Route.Post)?.id))
    }
  }

  fun keptPlace(): Pair<Int, Int>? {
    val id = _active.value
    val left = liveRun?.survivors(_tabs.value) ?: return null
    val index = left.keys.indexOf(id)
    return if (index < 0) null else (index + 1) to left.size
  }

  private val liveRun get() = keptRun?.takeUnless { it.over }

  private fun inKeptRun(id: TabId) = liveRun?.contains(id) == true

  private fun runQueue(all: List<TabState>, gone: Set<TabId> = emptySet()) = RunQueue(all, gone, history::viewed)

  private fun endExhaustedRun(rest: List<TabState>) {
    if (liveRun?.survivors(rest)?.isEmpty() == true) endKeptRun()
  }

  fun keptRunOver(): Boolean = keptRun?.over == true

  private fun leaveKeptRunUnless(id: TabId) {
    if (!inKeptRun(id)) endKeptRun()
  }

  private val loaded = mutableStateMapOf<String, String>()

  private fun knownTitle(post: String): String? = Snapshot.withoutReadObservation { loaded[post] }

  private fun rememberTitle(route: Route.Post, title: String?): Boolean {
    if (route.label != null) return false
    val stored = title?.takeUnless { it.isBlank() }
    val before = if (stored == null) loaded.remove(route.id) else loaded.put(route.id, stored)
    return before != stored
  }

  private fun rememberTitle(tab: SavedTab) {
    val title = tab.title ?: return
    val post = tab.routes.last() as? Route.Post ?: return
    rememberTitle(post, title)
  }

  fun loadedTitle(route: Route.Post, title: String?) {
    if (rememberTitle(route, title)) _tabs.value.forEach { it.titleChanged(route.id) }
  }

  fun forgetTitles() {
    loaded.clear()
    _tabs.value.forEach(TabState::titlesChanged)
  }

  private var pinned by mutableStateOf(emptyList<Feed>())

  private val placer = SearchPlacer(::currentIndex, { pinned }, wayBackPath, clock)

  private var order: List<TabState>
    get() = _tabs.value
    set(value) = reorder(value, keptNotToday = emptySet())

  private var cachedIndex: QueueIndex? = null

  private var indexVersion by mutableIntStateOf(0)

  private fun invalidateIndex() {
    indexVersion++
  }

  private val tabObserver = object : TabObserver {
    override fun onChange() = markDirty()

    override fun onStructureChange() = invalidateIndex()

    override fun onLaterChange(tab: TabState, later: Boolean) {
      cachedIndex?.onLaterChanged(tab, later)
    }

    override fun onKeptReset(tab: TabState) {
      cachedIndex?.unviewed?.onReset(tab)
    }
  }

  private val tabHost = object : TabHost {
    override val tagNames: TagNameLookup get() = this@TabsController.tagNames

    override val observer: TabObserver get() = tabObserver

    override fun knownTitle(postId: String): String? = this@TabsController.knownTitle(postId)

    override fun onMaterialized(tab: TabState) {
      liveTabs += tab
    }
  }

  private fun liveWindow(): Set<TabState> {
    val all = _tabs.value
    val index = activeIndex(all)
    if (index !in all.indices) return emptySet()
    val active = all[index]
    val keep = LinkedHashSet<TabState>(8)
    keep += active
    all.getOrNull(index - 1)?.let { keep += it }
    all.getOrNull(index + 1)?.let { keep += it }
    neighbour(forward = false)?.let { keep += it }
    neighbour(forward = true)?.let { keep += it }
    sourceOf(active)?.let { keep += it }
    openerOf(active)?.let { keep += it }
    stepsBack.returnOf(active, moves = false)?.let { keep += it }
    return keep
  }

  private fun syncLiveTabs() {
    val keep = liveWindow()
    val iterator = liveTabs.iterator()
    while (iterator.hasNext()) {
      val tab = iterator.next()
      if (tab !in keep) {
        tab.passivate()
        iterator.remove()
      }
    }
    for (tab in keep) {
      tab.materialize()
      liveTabs += tab
    }
  }

  private fun currentIndex(): QueueIndex {
    val version = indexVersion
    val all = _tabs.value
    val existing = cachedIndex
    if (existing != null && existing.version == version && existing.tabs === all) return existing
    val rebuilt = Snapshot.withoutReadObservation { QueueIndex(all, version) }
    if (existing != null) rebuilt.unviewed.carryFrom(existing.unviewed)
    cachedIndex = rebuilt
    return rebuilt
  }

  internal fun queueIndex(): QueueIndex = currentIndex()

  internal fun queueIndexFor(tabs: List<TabState>): QueueIndex =
    if (tabs === _tabs.value) currentIndex() else QueueIndex(tabs)

  private fun reorder(value: List<TabState>, keptNotToday: Set<TabId>) {
    val before = _tabs.value
    val next = headingBlocks(value)
    _tabs.value = next
    if (before !== next) invalidateIndex()
    syncLiveTabs()
    countToday(before, next, keptNotToday)
  }

  private var counting = false

  private fun countToday(before: List<TabState>, after: List<TabState>, notToday: Set<TabId>) {
    val today = history.today?.takeIf { counting } ?: return
    if (before === after) return
    val beforeSet = before.toHashSet()
    val afterSet = after.toHashSet()
    before.forEach { tab -> if (tab !in afterSet) tab.countedKey?.let(today::closed) }
    after.forEach { tab -> if (tab !in beforeSet) tab.countedKey?.let(today::added) }
    val keptAfter = after.mapNotNullTo(HashSet()) { it.keptPostKey }
    before.forEach { tab ->
      if (tab !in afterSet && tab.id !in notToday) tab.keptPostKey?.takeIf { it !in keptAfter }?.let(today::keptLeft)
    }
    after.forEach { tab -> if (tab !in beforeSet) tab.keptPostKey?.let(today::keptBack) }
  }

  private val TabState.countedKey: SourceKey? get() = sourceKey?.takeIf { kind == QueueKind.Source }

  private val TabState.keptPostKey: String?
    get() = when (val route = top.takeIf { kind.isKept }) {
      is Route.Post -> route.id
      is Route.Book -> bookSeenId(route.id)
      else -> null
    }

  private fun headingBlocks(tabs: List<TabState>): List<TabState> {
    tabs.forEach { if (it.kind == QueueKind.Feed && it.block != null) it.block = null }
    return tabs
  }

  init {
    val saved = store.load()
    sessions = SessionClock.atLaunch(saved?.session?.takeIf { it.isNotBlank() }?.let(::SessionId))
    val interner = TabDataInterner()
    val restored = loneAtLaunch(saved?.tabs.orEmpty().filter { it.routes.isNotEmpty() }.distinctBy { it.id })
      .map { tab ->
        rememberTitle(tab)
        restoredTab(tab, interner)
      }
    if (restored.isEmpty()) bestEffort { store.clear() }
    val tabs = headingBlocks(restored.ifEmpty { listOf(newTab(listOf(Route.Grid(emptyList())))) })
    _tabs = MutableStateFlow(tabs)
    val activeId = saved?.tabs?.getOrNull(saved.activeIndex)?.id
    _active = MutableStateFlow(
      (tabs.firstOrNull { it.id.value == activeId } ?: tabs[(saved?.activeIndex ?: 0).coerceIn(tabs.indices)]).id,
    )
    rememberShown(activeTab)
    saved?.returns.orEmpty().forEach { (head, item) -> wayBackPath.record(TabId(head), TabId(item)) }
    laterOpens.rebuild(tabs) { placer.openSource(searchSource(it.search)) }
    jumps.restore(saved?.jumps.orEmpty())
    restoreFaded(saved?.faded.orEmpty())
    _closed.value = restoredClosed(saved?.closed.orEmpty())
    syncLiveTabs()
    val restoredFadedItems = !saved?.faded.isNullOrEmpty()
    val launchRevision = if (restoredFadedItems) -1L else revisions.value
    counting = true
    if (background != null) {
      startSaving(background, launchRevision)
      history.followSeen(background)
      if (knownTags != null) background.scope.launch {
        knownTags.collect {
          if (it != known) {
            known = it
            tagNamesRevisions.update { v -> v + 1 }
          }
        }
      }
    }
  }

  val tabs: StateFlow<List<TabState>> = _tabs.asStateFlow()
  val active: StateFlow<TabId> = _active.asStateFlow()

  val activeTab: TabState get() = tabOf(_active.value) ?: error("Active tab is not in the queue")

  fun open(route: Route, background: Boolean) = open(listOf(route), background)

  fun open(routes: List<Route>, background: Boolean): TabState? = mutate {
    val all = _tabs.value
    if (background) justOpened = null
    placer.openSource(routes.lastOrNull())?.let { source ->
      if (!background) goToSource(source)
      return@mutate source
    }
    val tab = newTab(routes, foundOn = placer.foundOnFor(activeTab, routes.lastOrNull()))
    val taken = closedBlockFor(all, tab.top)?.also { takeBack(it, by = tab) }
    order = placedWith(all, tab, taken) { rest ->
      if (background) placeForLater(rest, taken, tab.id) else endOfSession(rest)
    }
    if (!background) show(tab)
    null
  }

  fun openNewTab() = mutate {
    val from = activeTab
    if (open(Route.Grid(emptyList()), background = false) != null) return@mutate
    val tab = activeTab
    tab.openedFrom = from.id
    justOpened = tab.id
    wayBackPath.record(tab.id, from.id)
  }

  private fun takeBack(taken: TakenBack, by: TabState) {
    taken.posts.forEach { it.joinBlockOf(by) }
    taken.from?.let { from ->
      _closed.value.forEach { it.adopt(from, by.id) }
    }
  }

  private fun placeForLater(rest: List<TabState>, taken: TakenBack?, opened: TabId): Int =
    taken?.takeIf { it.holds(_active.value) }?.at ?: laterPlace(rest, opened)

  private fun laterPlace(all: List<TabState>, opened: TabId): Int {
    laterOpens.opened(opened, activeTab.head)
    return laterOpens.runEnd(all, activeIndex(all)) + 1
  }

  fun findsOf(search: List<String>): List<TabState> {
    val source = searchSource(search)
    val key = sourceKeyOf(source) ?: return emptyList()
    val kind = queueKind(source)
    return _tabs.value.filter { tab ->
      val found = tab.foundOn?.let { searchSource(it.search) } ?: return@filter false
      tab.kind == QueueKind.Source && tab.sourceKey != key && queueKind(found) == kind && sourceKeyOf(found) == key
    }
  }

  class BlockLeft(val search: List<String>, val landing: TabId)

  var onBlockLeft: ((BlockLeft) -> Unit)? = null

  private fun leftBlock(all: List<TabState>, index: Int, landing: TabState) {
    if (index !in all.indices || index != blockEndAt(all, index)) return
    val listener = onBlockLeft ?: return
    val item = all[index]
    if (landing.head == item.head) return
    val head = all.firstOrNull { it.id == item.head }
    val search = head?.takeIf { it.kind == QueueKind.Source }?.let { sourceSearch(it.top) }
      ?: item.closedSource
      ?: return
    listener(BlockLeft(search, landing.id))
  }

  fun moveInLine(id: TabId, next: TabId): Boolean {
    val all = _tabs.value
    val index = all.indexOfFirst { it.id == id }
    if (index < 0 || blockStart(all, index) != index) return false
    return moveBlock(all, index) { rest ->
      rest.indexOfFirst { it.id == next }.takeIf { it >= 0 }?.let { blockStart(rest, it) }
    }
  }

  private fun moveBlock(
    all: List<TabState>,
    index: Int,
    through: Int = blockEndAt(all, index),
    to: (rest: List<TabState>) -> Int?,
  ): Boolean {
    val block = blockStart(all, index)..through
    val rest = all.subList(0, block.first) + all.subList(block.last + 1, all.size)
    val at = to(rest) ?: return false
    mutate { order = rest.toMutableList().apply { addAll(at, all.slice(block)) } }
    return true
  }

  private fun endOfSession(all: List<TabState>): Int {
    val last = all.indexOfLast { it.addedIn == sessions.current }
    return if (last < 0) all.size else blockEndAt(all, last) + 1
  }

  internal fun closedBlock(tags: List<String>): List<TabState> = closedBlockIn(_tabs.value, Route.Grid(tags))

  fun sourceFor(key: SourceKey): TabState? = placer.sourceFor(key)

  fun pinFeeds(feeds: List<Feed>) {
    val gone = FeedItems.leaving(pinned, feeds)
    pinned = feeds
    val all = _tabs.value
    val leaving = if (gone.isEmpty()) emptyList() else all.filter { it.feed in gone }
    val toAdd = if (feeds.isEmpty()) emptyList() else FeedItems.added(feeds, all.mapNotNull { it.feed })
    if (leaving.isEmpty() && toAdd.isEmpty()) {
      feeds.forEach { feed -> all.firstOrNull { it.feed == feed }?.keepOnlyTop() }
      return
    }
    mutate {
      leaving.forEach(::clearTab)
      val ids = leaving.mapTo(mutableSetOf()) { it.id }
      val rest = all.filter { it.id !in ids }
      leaving.forEach { leaveKeptPosts(it, rest) }
      feeds.forEach { feed -> rest.firstOrNull { it.feed == feed }?.keepOnlyTop() }
      val added = toAdd.map { newTab(listOf(Route.Grid(listOf(it.tag)))) }
      order = added.fold(rest) { strip, feed ->
        placedWith(strip, feed, closedBlockFor(strip, feed.top)?.also { takeBack(it, by = feed) }) { kept -> kept.size }
      }.ifEmpty { listOf(newTab(listOf(Route.Grid(emptyList())))) }
      forgetLaterOpensGoneForGood()
      if (_active.value in ids) {
        val index = all.indexOfFirst { it.id == _active.value }
        show(all.take(index).lastOrNull { it.id !in ids } ?: _tabs.value.first())
      }
    }
  }

  fun isFeedItem(tab: TabState): Boolean = placer.isFeedItem(tab)

  fun canClose(tab: TabState): Boolean = !isFeedItem(tab)

  fun queuePositionOf(route: Route, tabs: List<TabState> = _tabs.value): Int? = queuePositions(tabs)(route)

  fun queuePositions(tabs: List<TabState> = _tabs.value): (Route) -> Int? = queueIndexFor(tabs).queuePositions

  fun keptPostsOf(tab: TabState): Int = currentIndex().keptPostsOf(tab.id)

  internal fun keptPostsOf(id: TabId): Int = currentIndex().keptPostsOf(id)

  fun sourceOf(tab: TabState): TabState? = currentIndex().sourceOf(tab)

  private fun goToSource(source: TabState) {
    val from = activeTab
    val loops = wayBackPath.returnsToBlock(_tabs.value, from.id, source.head)
    jump(source)
    if (from.head != source.head && !loops) wayBackPath.record(source.head, from.id)
  }

  fun jumpTo(id: TabId) {
    tabOf(id)?.let { mutate { jump(it) } }
  }

  fun showAtStart(id: TabId) {
    val all = _tabs.value
    val index = all.indexOfFirst { it.id == id }
    if (index < 0) return
    mutate {
      moveBlock(all, index, through = laterOpens.runEnd(all, index)) { 0 }
      jump(all[index])
    }
  }

  private fun jump(target: TabState) {
    val from = activeTab
    show(target, inRun = KeptRun::opened)
    jumps.remember(Jump(target.id, from.id))
  }

  fun jumpedFrom(tab: TabState, moves: Boolean = true): TabState? = stepsBack.jumpedFrom(tab, moves)

  fun backFromJump(id: TabId, moves: Boolean = true): Boolean {
    val tab = tabOf(id) ?: return false
    return if (moves) {
      mutate { stepsBack.backFromJump(tab, moves = true) }
    } else {
      stepsBack.backFromJump(tab, moves = false)
    }
  }

  fun backReturnOf(tab: TabState, moves: Boolean = true): TabState? = stepsBack.returnOf(tab, moves)

  fun backReturn(id: TabId, moves: Boolean = true): Boolean {
    val tab = tabOf(id) ?: return false
    return if (moves) mutate { stepsBack.backReturn(tab, moves = true) } else stepsBack.backReturn(tab, moves = false)
  }

  private fun tabOf(id: TabId): TabState? = currentIndex().tabOf(id)

  enum class BackStep { InItem, Return, CloseToOpener, ToPrevious }

  fun backStep(): BackStep? {
    val tab = activeTab
    return when {
      tab.backStackSize > 1 -> BackStep.InItem
      backReturnOf(tab) != null -> BackStep.Return
      openerOf(tab) != null -> BackStep.CloseToOpener
      tab.backsLikeALonePost && neighbour(forward = false) != null -> BackStep.ToPrevious
      else -> null
    }
  }

  fun exactSourceFor(route: Route): TabState? = placer.exactSourceFor(route)

  fun touch(id: TabId) {
    tabOf(id)?.touch(clock.now())
    order = _tabs.value
  }

  fun touchActive() {
    justOpened = null
    touch(_active.value)
  }

  fun keepAgain(id: TabId) {
    tabOf(id)?.keepAgain(clock.now())
  }

  fun foldIntoKept(copy: TabId, kept: TabId) {
    val extra = tabOf(copy) ?: return
    val original = tabOf(kept) ?: return
    mutate {
      val rest = _tabs.value - extra
      clearTab(extra)
      wayBackPath.bridgeClosed(listOf(extra), rest)
      endExhaustedRun(rest)
      reorder(rest, keptNotToday = setOf(copy))
      if (_active.value == copy) activate(kept)
      original.keepAgain(clock.now())
    }
  }

  fun keptPostSeen(postId: String, seen: SeenStore): Boolean =
    indexOfPost(postId)?.let { _tabs.value[it].seenSinceKept(seen) } == true

  fun seenFromGrid(grid: TabState, postId: String, seen: SeenStore): Boolean =
    keptFrom(grid)[postId]?.any { it.seenSinceKept(seen) } == true

  fun keptFrom(grid: TabState): Map<String, List<TabState>> =
    _tabs.value.filter { tab -> tab.block == grid.id && tab.top is Route.Post && sourceOf(tab) === grid }
      .groupBy { (it.top as Route.Post).id }

  fun seenFromBooks(books: TabState, bookId: String, seen: SeenStore): Boolean =
    _tabs.value.any { tab ->
      (tab.top as? Route.Book)?.id == bookId && sourceOf(tab) === books && tab.seenSinceKept(seen)
    }

  fun keptBookSeen(bookId: String, seen: SeenStore): Boolean =
    indexOfLone(Route.Book(bookId))?.let { _tabs.value[it].seenSinceKept(seen) } == true

  fun openInBlock(routes: List<Route>) = mutate {
    val all = _tabs.value
    val index = activeIndex(all)
    val tab = newTab(routes, block = all[index].head, closedSource = all[index].closedSource)
    insert(blockEndAt(all, index) + 1, tab)
    justOpened = null
  }

  fun openLone(route: Route) {
    require(route.isLone) { "Only a post or a book opens alone" }
    mutate {
      indexOfLone(route)?.let { index -> return@mutate jump(_tabs.value[index]) }
      val all = _tabs.value
      val index = activeIndex(all)
      val tab = newTab(
        listOf(route),
        block = all[index].head,
        closedSource = all[index].closedSource,
        openedFrom = all[index].id,
      )
      insert(index + 1, tab)
      show(tab, Arrival.Opened, KeptRun::opened)
    }
  }

  fun neighbour(forward: Boolean): TabState? {
    val all = _tabs.value
    val index = activeIndex(all)
    return landing(all, index, forward, wrap = false, wayOutAt(all, index, forward)?.to)
  }

  fun previous(): Boolean = step(TabMove.Previous, wrap = false)

  fun backToPrevious(moves: Boolean = true): Boolean = step(TabMove.StepBack(moves), wrap = false)

  fun next(): Boolean = step(TabMove.Next, wrap = false)

  fun previousOrWrapToLast() {
    step(TabMove.Previous, wrap = true)
  }

  private fun openInFront(route: Route, fromItem: Boolean = false, typed: Boolean = false) =
    applyInFront(placer.inFront(activeTab, route, fromItem = fromItem, typed = typed))

  private fun applyInFront(plan: FrontPlacement) {
    val all = _tabs.value
    val tab = newTab(listOf(plan.route), openedFrom = plan.openedFrom, refines = plan.refines, foundOn = plan.foundOn)
    plan.taken?.from?.let(wayBackPath::forget)
    plan.taken?.let { takeBack(it, by = tab) }
    order = placedWith(all, tab, plan.taken) { rest ->
      rest.indexOfFirst { it.id == plan.before }.takeIf { it >= 0 } ?: plan.taken?.at ?: 0
    }
    show(tab, plan.arrival)
    wayBackPath.record(tab.id, plan.wayBack)
  }

  fun search(route: Route.Grid, typed: Boolean = false): SearchPlacement = mutate {
    val tab = activeTab
    val placement = placer.placement(tab, route)
    when (placement) {
      SearchPlacement.AlreadyThere -> Unit
      is SearchPlacement.AtSource -> goToSource(placement.source)
      SearchPlacement.InFront -> openInFront(route, fromItem = true, typed = typed)
      SearchPlacement.InTab -> counted(tab) { tab.push(route) }
    }
    touch(_active.value)
    placement
  }

  fun changeSetting(route: Route.Grid) {
    val tab = activeTab
    if (tab.top != route) counted(tab) { tab.changeSetting(route) }
    touch(tab.id)
  }

  private fun counted(tab: TabState, change: () -> Unit) {
    val was = tab.countedKey
    change()
    if (counting) tab.countedKey?.let { history.today?.replaced(was, it) }
  }

  private sealed interface TabMove {
    val forward: Boolean

    data object Next : TabMove {
      override val forward = true
    }

    data object Previous : TabMove {
      override val forward = false
    }

    data class StepBack(val moves: Boolean) : TabMove {
      override val forward = false
    }
  }

  private fun step(move: TabMove, wrap: Boolean): Boolean {
    val all = _tabs.value
    val index = activeIndex(all)
    val wayOut = wayOutAt(all, index, move.forward)
    val landing = landing(all, index, move.forward, wrap, wayOut?.to) ?: return false
    moveTo(landing, move, wayOut)
    return true
  }

  fun wrapToFirst() {
    val first = _tabs.value.firstOrNull() ?: return
    if (!inKeptRun(_active.value)) leaveKeptRunUnless(first.id)
    moveTo(first, TabMove.Next, wayOut = null)
  }

  private fun moveTo(landing: TabState, move: TabMove, wayOut: LaterOpens.WayOut?) = mutate {
    val all = _tabs.value
    val index = activeIndex(all)
    val from = all.getOrNull(index)
    if (move.forward) from?.let(::movedOnFrom)
    if (liveRun == null) endKeptRun()
    val leftRunPost = from?.id?.takeIf { it == liveRun?.current }
    val backToDetourSource = liveRun != null && !landing.kind.isKept
    show(landing, if (backToDetourSource) Arrival.Back else Arrival.GoTo)
    when {
      leftRunPost != null -> jumps.forgetInto(listOf(leftRunPost, landing.id))
      move is TabMove.StepBack -> from?.let { stepsBack.withdrawStepBack(it, landing, move.moves) }
      landing.id == liveRun?.current -> jumps.forgetInto(listOf(landing.id))
      else -> from?.let { jumps.remember(Jump(landing.id, it.id, moved = true)) }
    }
    if (liveRun != null) return@mutate
    if (from != null && wayOut?.to?.id == landing.id) _wayBacks.tryEmit(wayOut.opener.title)
    if (move.forward) leftBlock(all, index, landing)
  }

  private fun blockEndAt(all: List<TabState>, index: Int): Int = queueIndexFor(all).blockEnd(index)

  private val _wayBacks = MutableSharedFlow<String>(
    extraBufferCapacity = 1,
    onBufferOverflow = BufferOverflow.DROP_OLDEST,
  )

  val wayBacks: SharedFlow<String> = _wayBacks.asSharedFlow()

  private fun landing(all: List<TabState>, index: Int, forward: Boolean, wrap: Boolean, wayOut: TabState?): TabState? {
    liveRun?.let { return it.landing(runQueue(all), all[index].id, forward) }
    wayOut?.let { return it }
    val next = index + if (forward) 1 else -1
    if (!wrap && next !in all.indices) return null
    return all[next.mod(all.size)]
  }

  private fun wayOutAt(
    all: List<TabState>,
    index: Int,
    forward: Boolean,
    targets: List<TabState> = all,
  ): LaterOpens.WayOut? =
    if (forward && index in all.indices && index == blockEndAt(all, index)) {
      wayBackPath.wayOut(all, index, targets)
    } else {
      null
    }

  private fun activeIndex(all: List<TabState>) = queueIndexFor(all).indexOf(_active.value)

  private fun insert(at: Int, tab: TabState) {
    order = _tabs.value.toMutableList().apply { add(at.coerceIn(0, size), tab) }
  }

  private fun show(
    tab: TabState,
    arrival: Arrival = Arrival.GoTo,
    inRun: KeptRun.(tab: TabState, from: TabId) -> KeptRun = KeptRun::shown,
  ) {
    liveRun?.let { keptRun = it.inRun(tab, _active.value) }
    justOpened = tab.id.takeIf { arrival == Arrival.Opened }
    backClosedTo = null
    clearedTo = null
    if (arrival == Arrival.GoTo && tab.id != _active.value) tab.openedFrom = null
    tab.materialize()
    if (_active.value != tab.id) _active.value = tab.id
    syncLiveTabs()
    rememberShown(tab)
    wayBackPath.reached(tab.id)
    tab.touch(clock.now())
  }

  private fun clearTab(tab: TabState) {
    shownKeptPosts.remove(tab)
    liveTabs.remove(tab)
    tab.passivate()
    tab.clear()
  }

  private fun rememberShown(tab: TabState) {
    if (tab.kind != QueueKind.KeptPost) return
    shownKeptPosts.remove(tab)
    shownKeptPosts += tab
    while (shownKeptPosts.size > RECENT_POST_TABS) {
      val oldest = shownKeptPosts.first()
      clearTab(oldest)
      _evicted.tryEmit(oldest.id)
    }
  }

  fun openPosts(tabs: List<TabState>): Set<String> =
    tabs.mapNotNullTo(mutableSetOf()) { (it.top as? Route.Post)?.id }

  fun indexOfPost(postId: String): Int? =
    _tabs.value.indexOfFirst { (it.top as? Route.Post)?.id == postId }.takeIf { it >= 0 }

  fun keptBooks(tabs: List<TabState>): Set<String> = tabs.mapNotNullTo(mutableSetOf()) { (it.top as? Route.Book)?.id }

  fun indexOfLone(route: Route): Int? = when (route) {
    is Route.Post -> indexOfPost(route.id)
    is Route.Book -> _tabs.value.indexOfFirst { (it.top as? Route.Book)?.id == route.id }.takeIf { it >= 0 }
    else -> null
  }

  fun activate(id: TabId) {
    val tab = tabOf(id) ?: return
    mutate {
      jumps.forgetInto(listOf(id))
      leaveKeptRunUnless(id)
      show(tab)
    }
  }

  val closed: StateFlow<List<ClosedTab>> = _closed.asStateFlow()

  fun forgetClosed() {
    if (_closed.value.isNotEmpty()) mutate { _closed.value = emptyList() }
    forgetLaterOpensGoneForGood()
  }

  private fun rememberClosed(closedTab: ClosedTab) {
    _closed.value = (_closed.value + closedTab).takeLast(REOPENABLE)
    forgetLaterOpensGoneForGood()
  }

  private fun forgetLaterOpensGoneForGood() {
    val reopenable = _closed.value.flatMap { closed -> closed.members.flatMap { listOfNotNull(it.id, it.block) } }
    laterOpens.forgetAllBut(_tabs.value.mapTo(HashSet()) { it.head } + reopenable)
  }

  fun close(id: TabId, toPrevious: Boolean = false): ClosedTab? = closeLandingOn(id, toPrevious, landOn = null)

  private fun closeLandingOn(id: TabId, toPrevious: Boolean, landOn: TabId?): ClosedTab? {
    val all = _tabs.value
    val index = all.indexOfFirst { it.id == id }
    if (index < 0 || !canClose(all[index])) return null
    return mutate {
      dropped(all[index])
      val rest = all - all[index]
      val opener = landOn?.let { target -> rest.firstOrNull { it.id == target } }
      val landing = if (_active.value != id) null else if (opener != null) {
        if (inKeptRun(id)) leaveKeptRunUnless(opener.id)
        opener
      } else {
        val runTarget = liveRun?.landing(runQueue(all, gone = setOf(id)), id, !toPrevious)
        if (runTarget == null && inKeptRun(id)) keptRun = keptRun?.copy(over = true)
        val back = wayOutAt(all, index, forward = !toPrevious, targets = rest)?.to
        runTarget ?: back
          ?: rest.getOrNull(if (toPrevious) index - 1 else index)
          ?: if (toPrevious) rest.firstOrNull() else rest.lastOrNull()
      }
      endExhaustedRun(rest)
      val wayBack = landing?.id?.takeIf { it == wayBackPath[all[index].head] }
      val handedOver = if (landOn == null) stepsBack.handedOver(all[index], landing, gone = setOf(id)) else null
      val closedTab = ClosedTab(
        listOf(member(all[index], index).copy(wayBack = wayBack)), activeMember = 0.takeIf { _active.value == id },
        keptStay = leaveKeptPosts(all[index], all),
        tagNames = tagNames,
        closedAt = clock.now(),
        handedOver = handedOver,
      )
      rememberClosed(closedTab)
      clearTab(all[index])
      wayBackPath.bridgeClosed(listOf(all[index]), rest)
      if (rest.isEmpty()) {
        val fresh = newTab(listOf(Route.Grid(emptyList())))
        order = listOf(fresh)
        show(fresh)
      } else {
        order = rest
        landing?.let { show(it, Arrival.Back) }
        handedOver?.let(jumps::remember)
        val plainForwardClose = landOn == null && !toPrevious && keptRun == null
        if (landing != null && plainForwardClose) leftBlock(all, index, landing)
      }
      closedTab
    }
  }

  fun openerOf(tab: TabState): TabState? {
    if (!tab.aloneInItsTab(posts = true)) return null
    if (tab.id != justOpened || tab.addedIn != sessions.current || !canClose(tab)) return null
    if (placer.used(tab)) return null
    return stepsBack.openedFromItem(tab)
  }

  fun reachedAgain() {
    justOpened = null
  }

  fun closeBack(id: TabId): ClosedTab? {
    val tab = tabOf(id) ?: return null
    val opener = openerOf(tab) ?: return null
    return closeLandingOn(id, toPrevious = false, landOn = opener.id)?.also { backClosedTo = opener.id }
  }

  var backClosedTo: TabId? = null
    private set

  fun keepForLater(closedTab: ClosedTab): Boolean {
    if (closedTab !in _closed.value) return false
    return mutate {
      val before = _tabs.value.mapTo(HashSet()) { it.id }
      bringBack(closedTab, BringBack.ForLater)
      val tab = _tabs.value.firstOrNull { it.id !in before } ?: return@mutate true
      tab.openedFrom = null
      wayBackPath.forget(tab.id)
      if (tab.top?.isLone == true) {
        val all = _tabs.value
        val index = all.indexOf(tab)
        move(index, blockEndAt(all, index))
      } else {
        val all = _tabs.value
        moveBlock(all, all.indexOf(tab)) { rest -> laterPlace(rest, tab.id) }
      }
      true
    }
  }

  suspend fun awaitNextAction() {
    val queue = combine(_tabs, _active) { all, id -> all to id }.drop(1)
    val inItem = snapshotFlow { activeTab.let { it.routesSnapshot() to it.topIsTouchedGrid } }.drop(1)
    merge(queue, inItem).first()
  }

  fun openBooks(route: Route, typed: Boolean = false) = mutate {
    val tab = activeTab
    when (val placement = placer.books(tab, route, typed)) {
      BooksPlacement.AlreadyThere -> Unit
      BooksPlacement.PopTo -> while (tab.top != route) tab.pop()
      BooksPlacement.Push -> tab.push(route)
      is BooksPlacement.AtSource -> goToSource(placement.source)
      is BooksPlacement.InFront -> applyInFront(placement.plan)
    }
    touch(_active.value)
  }

  sealed interface Reopened {
    val ids: Set<TabId>

    data class Restored(override val ids: Set<TabId>) : Reopened

    data class AlreadyOpen(val tab: TabId, val position: Int) : Reopened {
      override val ids: Set<TabId> get() = setOf(tab)
    }
  }

  fun reopenClosed(): Reopened? {
    val latest = _closed.value.lastOrNull() ?: return null
    return reopen(latest)?.also { _reopened.tryEmit(it.ids) }
  }

  private val _reopened = MutableSharedFlow<Set<TabId>>(
    extraBufferCapacity = 1,
    onBufferOverflow = BufferOverflow.DROP_OLDEST,
  )

  val reopened: SharedFlow<Set<TabId>> = _reopened.asSharedFlow()

  fun reopen(closedTab: ClosedTab, closing: Closing = Closing.of(closedTab)): Reopened? =
    bringBack(closedTab, if (closing.reopensInPlace) BringBack.InPlace else BringBack.ToFront)

  private enum class BringBack { ToFront, InPlace, ForLater }

  private fun bringBack(closedTab: ClosedTab, way: BringBack): Reopened? {
    val position = _closed.value.indexOf(closedTab)
    if (position < 0) return null
    return mutate {
      val current = _closed.value[position]
      val open = if (way != BringBack.ForLater && !current.cleared && current.size == 1) {
        sourceKeyOf(current.routes)?.let(placer::sourceFor)
      } else {
        null
      }
      if (open != null) {
        jump(open)
        return@mutate Reopened.AlreadyOpen(open.id, existingPosition(_tabs.value, _tabs.value.indexOf(open)))
      }
      val strip = _tabs.value.toMutableList()
      val placed = mutableListOf<Int>()
      var activate: TabState? = null
      val renamed = mutableMapOf<TabId, TabId>()
      val added = mutableSetOf<TabId>()
      current.members.forEachIndexed { i, member ->
        val leftBehind = member.id?.let { id -> strip.indexOfFirst { it.block == id && it.closedSource != null } } ?: -1
        val at = if (leftBehind >= 0) leftBehind else member.index.coerceAtMost(strip.size)
        noteTitle(member)
        val tab = newTab(
          member.routes, member.block, addedIn = member.addedIn, place = member.place, keptAt = member.keptAt,
          closedSource = member.closedSource, gridTouched = member.gridTouched, mosaic = member.mosaic,
          openedFrom = member.openedFrom, refines = member.refines, preview = member.preview, foundOn = member.foundOn,
          later = member.later,
        )
        member.id?.let { renamed[it] = tab.id }
        added += tab.id
        strip.add(at, tab)
        placed += at
        if (way != BringBack.ForLater &&
          ((current.size == 1 && way == BringBack.ToFront) || current.activeMember == i)
        ) {
          activate = tab
        }
      }
      strip.forEach { tab ->
        tab.block?.let(renamed::get)?.let {
          tab.block = it
          tab.closedSource = null
        }
        tab.openedFrom?.let(renamed::get)?.let { tab.openedFrom = it }
      }
      wayBackPath.renamed(renamed)
      laterOpens.renamed(renamed)
      jumps.renamed(renamed)
      current.handedOver?.let(jumps::withdraw)
      val back = renamed.values.toSet()
      val laterBack = strip.filter { it.id in back && it.later }.mapTo(mutableSetOf()) { it.id }
      renamed.forEach { (old, new) -> droppedFrom.remove(old)?.let { droppedFrom[new] = it } }
      droppedFrom.keys.toList().forEach { block -> droppedFrom[block] = droppedFrom.getValue(block) - renamed.keys }
      keptRun = keptRun?.reopened(renamed) { it in laterBack }
      fun shifted(index: Int) = placed.fold(index) { at, returned -> if (returned <= at) at + 1 else at }
      _closed.value = _closed.value.filterIndexed { i, _ -> i != position }.mapIndexed { i, later ->
        (if (i >= position) later.moved(::shifted) else later).renamed(renamed)
      }
      val before = _tabs.value
      val unpinned = FeedItems.leaving(emptyList(), pinned)
      val dropped = mutableMapOf<TabState, TabState?>()
      strip.removeAll { tab ->
        if (before.any { it === tab }) return@removeAll false
        val feed = tab.feed ?: return@removeAll false
        val item = if (feed in pinned) before.firstOrNull { it.feed == feed } ?: return@removeAll false else null
        if (feed !in pinned && feed !in unpinned) return@removeAll false
        if (activate === tab) activate = item
        dropped[tab] = item
        clearTab(tab)
        true
      }
      dropped.forEach { (tab, item) ->
        val joining = strip.filter { it.block == tab.id }
        if (item == null) {
          leaveKeptPosts(tab, strip)
        } else if (joining.isNotEmpty()) {
          joining.forEach { it.block = item.id }
          strip.removeAll(joining)
          strip.addAll(blockEnd(strip, strip.indexOf(item)) + 1, joining)
        }
      }
      order = strip
      activate?.let {
        show(it, if (it.openedFrom != null) Arrival.Opened else Arrival.GoTo, KeptRun::shownAgain)
      }
      activate?.let { grid ->
        openerOf(grid)?.let { opener ->
          if (opener.head != grid.head && wayBackPath[grid.head] == null) wayBackPath.record(grid.head, opener.id)
        }
      }
      current.members.forEach { member ->
        val item = member.wayBack ?: return@forEach
        val head = (member.block ?: member.id)?.let { renamed[it] ?: it } ?: return@forEach
        if (_tabs.value.any { it.head == head } && wayBackPath[head] == null) {
          wayBackPath.record(head, renamed[item] ?: item)
        }
      }
      Reopened.Restored(added - dropped.keys.map { it.id })
    }
  }

  private fun member(tab: TabState, index: Int) = ClosedTab.Member(
    tab.routesSnapshot(), index, tab.id, tab.block, tab.addedIn, tab.place, tab.keptAt,
    tab.closedSource, tab.loadedTitle, gridTouched = tab.savedTouched == true, mosaic = tab.mosaic,
    openedFrom = tab.openedFrom, refines = tab.refines, preview = tab.preview, foundOn = tab.foundOn, later = tab.later,
  )

  private fun noteTitle(member: ClosedTab.Member) {
    val post = member.routes.lastOrNull() as? Route.Post
    if (post != null && member.title != null) loadedTitle(post, member.title)
  }

  private fun leaveKeptPosts(closing: TabState, remaining: List<TabState>): Int {
    val search = sourceSearch(closing.top)?.takeIf { headsKeptPosts(closing.kind) } ?: return 0
    val kept = remaining.filter { it.block == closing.id && it !== closing }
    kept.forEach { it.closedSource = search }
    return kept.size
  }

  fun clearAll() = mutate {
    counting = false
    try {
      closeAll(_tabs.value.map { it.id })
      wayBackPath.clear()
      jumps.clear()
      keptRun = null
      droppedFrom.clear()
      val feeds = _tabs.value.filter(::isFeedItem)
      if (feeds.isEmpty()) return@mutate
      feeds.forEach(::clearTab)
      val browse = newTab(listOf(Route.Grid(emptyList())))
      order = listOf(browse) + feeds.mapNotNull { it.feed }.map { newTab(listOf(Route.Grid(listOf(it.tag)))) }
      show(browse)
    } finally {
      counting = true
    }
  }

  fun closeAll(ids: Collection<TabId>): ClosedTab? {
    val all = _tabs.value
    val wanted = ids.toSet() - all.filter(::isFeedItem).map { it.id }.toSet()
    val indices = all.indices.filter { all[it].id in wanted }
    when (indices.size) {
      0 -> return null
      1 -> return close(all[indices.single()].id)
    }
    return closeBatch(all, indices, cleared = false) { closing, rest ->
      closing.forEach(::dropped)
      closing.forEach(::clearTab)
      closing.forEach { leaveKeptPosts(it, rest) }
    }
  }

  private fun closeBatch(
    all: List<TabState>,
    indices: List<Int>,
    cleared: Boolean,
    keptNotToday: Set<TabId> = emptySet(),
    takeOut: (closing: List<TabState>, rest: List<TabState>) -> Unit,
  ): ClosedTab = mutate {
    val wanted = indices.mapTo(HashSet()) { all[it].id }
    val shown = activeTab
    val activeIndex = all.indexOf(shown)
    val activeMember = indices.indexOf(activeIndex).takeIf { it >= 0 }
    val landing = activeMember?.let { closedLanding(all, activeIndex, wanted) }
    val wayBack = landing?.id?.takeIf { it == wayBackPath[shown.head] }
    val handedOver = stepsBack.handedOver(shown, landing, wanted)
    val batch = ClosedTab(
      members = indices.map {
        member(all[it], it).let { m -> if (it == activeIndex) m.copy(wayBack = wayBack) else m }
      },
      activeMember = activeMember,
      cleared = cleared,
      tagNames = tagNames,
      closedAt = clock.now(),
      handedOver = handedOver,
    )
    rememberClosed(batch)
    val rest = all.filter { it.id !in wanted }
    val closing = indices.map(all::get)
    takeOut(closing, rest)
    wayBackPath.bridgeClosed(closing, rest)
    if (rest.isEmpty()) {
      val fresh = newTab(listOf(Route.Grid(emptyList())))
      reorder(listOf(fresh), keptNotToday)
      show(fresh)
    } else {
      reorder(rest, keptNotToday)
      landing?.let { show(it, Arrival.Back) }
      handedOver?.let(jumps::remember)
    }
    endExhaustedRun(rest)
    batch
  }

  private fun after(all: List<TabState>, index: Int, gone: Set<TabId>) =
    all.drop(index + 1).firstOrNull { it.id !in gone }

  private fun before(all: List<TabState>, index: Int, gone: Set<TabId>) = all.take(index).lastOrNull { it.id !in gone }

  fun viewedKeptPosts(seen: SeenStore): List<TabId> = _tabs.value
    .filter { it.kind.isKept && it.viewedSinceKept(seen) }
    .map { it.id }

  internal fun hasUnviewedKeptPost(seen: SeenStore): Boolean = currentIndex().unviewed.hasAny(seen)

  fun keptPostsLeftToView(seen: SeenStore): Int {
    val index = currentIndex()
    val kept = index.keptTabs
    var left = 0
    for (i in index.unviewed.firstIndex(seen) until kept.size) {
      if (!kept[i].viewedSinceKept(seen)) left++
    }
    return left
  }

  fun keptPostsForLater(): Int = currentIndex().keptTabs.count { it.later }

  fun everyKeptPostViewed(seen: SeenStore): Boolean =
    currentIndex().let { it.keptTabs.isNotEmpty() && !it.unviewed.hasAny(seen) }

  fun clearViewed(seen: SeenStore): ClosedTab? {
    val wanted = viewedKeptPosts(seen).toSet()
    if (wanted.isEmpty()) return null
    val all = _tabs.value
    val indices = all.indices.filter { all[it].id in wanted }
    val notToday = history.today?.startOfToday()?.let { since ->
      indices.map(all::get).filter { !it.seenSinceKept(seen, since) }.mapTo(HashSet()) { it.id }
    }
    val batch = closeBatch(all, indices, cleared = true, keptNotToday = notToday.orEmpty()) { closing, _ ->
      closing.forEach(::clearTab)
      sessions.startNew()
      droppedFrom.clear()
    }
    if (batch.activeMember != null) clearedTo = _active.value
    return batch
  }

  private fun closedLanding(all: List<TabState>, index: Int, gone: Set<TabId>): TabState? {
    val shown = all[index]
    val rest = all.filter { it.id !in gone }
    liveRun?.landing(runQueue(all, gone), shown.id, forward = true)?.let { return it }
    val next = after(all, index, gone)
    if (next?.head != shown.head) {
      val standing = all.filter { it.id !in gone || it === shown }
      wayBackPath.wayOut(standing, standing.indexOf(shown), targets = rest)?.to?.let { return it }
    }
    return next ?: before(all, index, gone)
  }

  var clearedTo: TabId? = null
    private set

  private fun restoreFaded(faded: List<SavedFaded>) {
    if (faded.isEmpty()) return
    val open = _tabs.value.mapTo(HashSet()) { it.id.value }
    val queue = QueueDraft(_tabs.value)
    faded.sortedBy { it.at }
      .filter { it.tabs.firstOrNull()?.id !in open }
      .map { block -> block.tabs.filter { it.routes.isNotEmpty() }.distinctBy { it.id } }
      .filter { it.isNotEmpty() }
      .forEach { block ->
        block.forEach(::rememberTitle)
        placeFaded(block.first(), block.drop(1), queue)
      }
    order = queue.tabs
  }

  private fun placeFaded(head: SavedTab, kept: List<SavedTab>, queue: QueueDraft) {
    fun keptIn(source: TabState) = kept.map { tab ->
      newTab(
        tab.routes,
        block = blockUnder(source, tab.routes.last()),
        keptAt = tab.keptAt?.let(Instant::fromEpochSeconds),
      )
    }
    val open = sourceKeyOf(head.routes.last())?.let(queue::sourceFor)
    if (open != null) {
      queue.addToBlockOf(open, keptIn(open))
    } else {
      val source = newTab(
        head.routes,
        place = head.place,
        gridTouched = head.gridTouched == true,
        mosaic = QueueMosaic.restored(head.mosaic, head.posts),
        preview = head.preview,
      )
      queue.addSource(source, keptIn(source))
    }
  }

  fun backToStart(gOnly: Boolean) {
    _tabs.value.firstOrNull { !(gOnly && isAdult(it, null)) }?.let { mutate { show(it) } }
  }

  fun tabsToTheRight(): List<TabId> {
    val all = _tabs.value
    return all.drop(all.indexOfFirst { it.id == _active.value } + 1).filter(::canClose).map { it.id }
  }

  fun otherTabs(): List<TabId> = _tabs.value.filter { it.id != _active.value && canClose(it) }.map { it.id }

  fun duplicateTabs(): List<TabId> {
    val all = _tabs.value
    val byPost = all.filter { it.top is Route.Post }.groupBy { (it.top as Route.Post).id }.values
    val closing = byPost.flatMapTo(mutableSetOf()) { copies ->
      val kept = copies.firstOrNull { it.id == _active.value } ?: copies.first()
      copies.filter { it !== kept }.map { it.id }
    }
    return all.map { it.id }.filter { it in closing }
  }

  fun favouritedTabs(isFavourited: (postId: String) -> Boolean): List<TabId> =
    _tabs.value.filter { tab -> (tab.top as? Route.Post)?.let { isFavourited(it.id) } == true }.map { it.id }

  fun move(from: Int, to: Int) {
    val all = _tabs.value
    if (from !in all.indices || to !in all.indices || from == to) return
    mutate { order = all.toMutableList().apply { add(to, removeAt(from)) } }
  }

  fun moveToEnd(id: TabId): Boolean {
    val all = _tabs.value
    val index = all.indexOfFirst { it.id == id }
    if (index < 0 || blockStart(all, index) != index) return false
    return moveBlock(all, index) { rest -> rest.size }
  }

  fun showBrowse() {
    val browse = Route.Grid(emptyList())
    val from = activeTab
    if (from.top == browse) return
    mutate {
      val all = _tabs.value
      val index = all.indexOfFirst { it.top == browse }
      if (index < 0) return@mutate openInFront(browse)
      val grid = all[index]
      if (from.head == grid.head) return@mutate show(grid)
      moveBlock(all, index) { rest -> rest.indexOfFirst { it.head == from.head } }
      show(grid)
      wayBackPath.record(grid.id, from.id)
    }
  }

  @OptIn(FlowPreview::class)
  private fun startSaving(background: TabsBackground, launchRevision: Long) {
    background.scope.launch {
      var lastSavedDigest: ByteString? = null
      revisions
        .filter { it != launchRevision }
        .debounce(SAVE_DELAY)
        .collect {
          runCatching {
            val saved = readInSnapshot(
              background.snapshotThread,
              capture = { Triple(_tabs.value, _active.value, _closed.value) },
              read = { (tabs, active, closed) -> savedState(tabs, active, closed) },
            )
            val digest = savedTabsDigest(saved)
            if (digest != lastSavedDigest) {
              store.save(saved)
              lastSavedDigest = digest
            }
          }.onFailure { if (it is CancellationException) throw it }
        }
    }
  }

  internal fun saved(): SavedTabs = savedState(_tabs.value, _active.value)

  private fun savedState(all: List<TabState>, active: TabId, closed: List<ClosedTab> = _closed.value): SavedTabs =
    savedState(all, all.indexOfFirst { it.id == active }.coerceAtLeast(0), closed)

  private fun startOfToday(): Instant =
    zone().let { zone -> clock.now().toLocalDateTime(zone).date.atStartOfDayIn(zone) }

  private fun restoredClosed(saved: List<SavedClosed>): List<ClosedTab> {
    val since = startOfToday().epochSeconds
    return saved.filter { it.at >= since }.takeLast(REOPENABLE).mapNotNull { entry ->
      if (entry.members.isEmpty() || entry.members.any { it.routes.isEmpty() }) return@mapNotNull null
      ClosedTab(
        entry.members.map(::restoredMember),
        activeMember = entry.active?.takeIf { it in entry.members.indices },
        cleared = entry.cleared == true,
        keptStay = entry.keptStay ?: 0,
        tagNames = tagNames,
        closedAt = Instant.fromEpochSeconds(entry.at),
        handedOver = entry.handedOver?.restored(),
      )
    }
  }

  private fun savedClosed(closed: ClosedTab) = SavedClosed(
    at = closed.closedAt.epochSeconds,
    members = closed.members.map { member ->
      SavedClosedMember(
        index = member.index,
        routes = member.routes,
        id = member.id?.value,
        block = member.block?.value,
        addedIn = member.addedIn.value,
        place = member.place,
        keptAt = member.keptAt?.epochSeconds,
        closedSource = member.closedSource,
        title = member.title,
        gridTouched = true.takeIf { member.gridTouched },
        mosaic = member.mosaic?.thumbs?.takeIf { it.isNotEmpty() },
        posts = member.mosaic?.posts,
        openedFrom = member.openedFrom?.value,
        refines = member.refines,
        preview = member.preview,
        foundOn = member.foundOn,
        wayBack = member.wayBack?.value,
        later = true.takeIf { member.later },
      )
    },
    active = closed.activeMember,
    cleared = true.takeIf { closed.cleared },
    keptStay = closed.keptStay.takeIf { it > 0 },
    handedOver = closed.handedOver?.saved(),
  )

  private fun restoredMember(saved: SavedClosedMember) = ClosedTab.Member(
    routes = saved.routes,
    index = saved.index,
    id = saved.id?.let(::TabId),
    block = saved.block?.let(::TabId),
    addedIn = saved.addedIn?.let(::SessionId) ?: SessionId.EARLIER,
    place = saved.place,
    keptAt = saved.keptAt?.let(Instant::fromEpochSeconds),
    closedSource = saved.closedSource,
    title = saved.title,
    gridTouched = saved.gridTouched == true,
    mosaic = QueueMosaic.restored(saved.mosaic, saved.posts),
    openedFrom = saved.openedFrom?.let(::TabId),
    refines = saved.refines,
    preview = saved.preview,
    foundOn = saved.foundOn,
    wayBack = saved.wayBack?.let(::TabId),
    later = saved.later == true,
  )

  private fun savedState(tabs: List<TabState>, activeIndex: Int, closed: List<ClosedTab>): SavedTabs {
    val ids by lazy(LazyThreadSafetyMode.NONE) { tabs.mapTo(HashSet()) { it.id } }
    val heads by lazy(LazyThreadSafetyMode.NONE) { tabs.mapTo(HashSet()) { it.head } }
    val reopenable = startOfToday().let { since -> closed.filter { it.closedAt >= since } }
    val closedIds by lazy(LazyThreadSafetyMode.NONE) {
      reopenable.flatMapTo(HashSet()) { batch -> batch.members.mapNotNull { it.id } }
    }
    return SavedTabs(
      activeIndex = activeIndex,
      tabs = tabs.map { it.savedForm },
      version = SavedTabs.VERSION,
      session = sessions.current.value,
      returns = wayBackPath.saved(heads, ids),
      jumps = jumps.saved { it in ids || it in closedIds },
      closed = reopenable.map(::savedClosed),
    )
  }

  private fun restoredTab(tab: SavedTab, interner: TabDataInterner): TabState = TabState(
    id = TabId(interner.internNonNull(tab.id)),
    initial = interner.restoredTabData(tab, clock.now()),
    host = tabHost,
    startLive = false,
  )

  private fun newTab(
    routes: List<Route>,
    block: TabId? = null,
    addedIn: SessionId = sessions.current,
    place: GridPlace? = null,
    keptAt: Instant? = null,
    closedSource: List<String>? = null,
    gridTouched: Boolean = false,
    mosaic: QueueMosaic? = null,
    openedFrom: TabId? = null,
    refines: List<String>? = null,
    preview: SourcePreview? = null,
    foundOn: FoundOn? = null,
    later: Boolean = false,
    id: TabId = TabId(Uuid.random().toString()),
    touched: Instant = clock.now(),
  ): TabState {
    val top = routes.lastOrNull()
    val keptRoute = keptRoute(top)
    val kept = keptAt ?: touched.takeIf { keptRoute != null }
    val data = TabData(
      routes = routes,
      grid = gridTabState(top, place, mosaic, preview, gridTouched),
      touchedSeconds = touched.epochSeconds,
      touchedNanos = touched.nanosecondsOfSecond,
      keptFor = keptRoute?.takeIf { kept != null },
      keptAtSeconds = kept?.epochSeconds ?: 0L,
      keptAtNanos = kept?.nanosecondsOfSecond ?: 0,
      laterFor = keptRoute?.takeIf { later },
      foundOn = foundOn,
      block = block,
      refines = refines,
      addedIn = addedIn,
      openedFrom = openedFrom,
      closedSource = closedSource,
    )
    return TabState(id, data, tabHost, startLive = true)
  }

  companion object {
    val SAVE_DELAY = 1.seconds

    const val REOPENABLE = 20

    const val RECENT_POST_TABS = 10

  }
}
