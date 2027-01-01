package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.Feed
import dev.marzahn.sankaku.data.BooksPlace
import dev.marzahn.sankaku.data.GridPlace
import dev.marzahn.sankaku.isLone
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.queue.SessionId
import dev.marzahn.sankaku.queue.SourceKey
import dev.marzahn.sankaku.ui.components.ShortSource
import kotlin.concurrent.Volatile
import kotlin.time.Instant

@JvmInline
value class TabId(val value: String)

internal interface TabHost {
  val tagNames: TagNameLookup

  val observer: TabObserver

  fun knownTitle(postId: String): String?

  fun onMaterialized(tab: TabState)
}

private object DetachedTabHost : TabHost {
  override val tagNames: TagNameLookup = NoTagNames

  override val observer: TabObserver = TabObserver.None

  override fun knownTitle(postId: String): String? = null

  override fun onMaterialized(tab: TabState) = Unit
}

internal data class GridTabState(
  val placed: Pair<Route.Grid, GridPlace>? = null,
  val mosaicFor: Pair<Route.Grid, QueueMosaic>? = null,
  val previewFor: Pair<Route.Grid, SourcePreview>? = null,
  val touchedGrid: Route.Grid? = null,
)

internal fun gridTabState(
  top: Route?,
  place: GridPlace?,
  mosaic: QueueMosaic?,
  preview: SourcePreview?,
  gridTouched: Boolean,
): GridTabState? {
  val gridTop = top as? Route.Grid ?: return null
  val state = GridTabState(
    placed = place?.let { gridTop to it },
    mosaicFor = mosaic?.let { gridTop to it },
    previewFor = preview?.let { gridTop to it },
    touchedGrid = gridTop.takeIf { gridTouched },
  )
  return state.takeIf { it != GridTabState() }
}

private sealed interface TabSlot {
  val data: TabData
}

internal data class TabData(
  val routes: List<Route>,
  val grid: GridTabState? = null,
  val touchedSeconds: Long = 0L,
  val touchedNanos: Int = 0,
  val keptFor: Route? = null,
  val keptAtSeconds: Long = 0L,
  val keptAtNanos: Int = 0,
  val laterFor: Route? = null,
  val addedIn: SessionId = SessionId.EARLIER,
  val foundOn: FoundOn? = null,
  val closedSource: List<String>? = null,
  val block: TabId? = null,
  val titleVersion: Int = 0,
  val refines: List<String>? = null,
  val openedFrom: TabId? = null,
  val coveringRoutes: Set<Route> = emptySet(),
  val booksPlaced: Pair<Route.Books, BooksPlace>? = null,
) : TabSlot {
  override val data: TabData get() = this

  @Volatile
  var cachedSaved: SavedTab? = null

  fun withKept(now: Instant, stampRoute: Route?, clearLater: Boolean): TabData = copy(
    touchedSeconds = now.epochSeconds,
    touchedNanos = now.nanosecondsOfSecond,
    keptFor = stampRoute ?: keptFor,
    keptAtSeconds = if (stampRoute != null) now.epochSeconds else keptAtSeconds,
    keptAtNanos = if (stampRoute != null) now.nanosecondsOfSecond else keptAtNanos,
    laterFor = if (clearLater) null else laterFor,
  )

  fun keptDiffersFrom(other: TabData): Boolean =
    keptFor != other.keptFor || keptAtSeconds != other.keptAtSeconds || keptAtNanos != other.keptAtNanos
}

private class LiveSlot(
  initial: TabData,
  val backStack: NavBackStack<NavKey>,
) : TabSlot {
  override var data by mutableStateOf(initial)
}

private class ShownTabState {
  val viewModelStore = ViewModelStore()
  val entryStores = mutableMapOf<Any, ViewModelStore>()
  val described = mutableMapOf<Any, Described>()

  fun clear() {
    entryStores.values.forEach { it.clear() }
    entryStores.clear()
    described.clear()
    viewModelStore.clear()
  }
}

interface TabObserver {
  fun onChange()

  fun onStructureChange()

  fun onLaterChange(tab: TabState, later: Boolean)

  fun onKeptReset(tab: TabState)

  object None : TabObserver {
    override fun onChange() = Unit

    override fun onStructureChange() = Unit

    override fun onLaterChange(tab: TabState, later: Boolean) = Unit

    override fun onKeptReset(tab: TabState) = Unit
  }
}

@Suppress("TooManyFunctions")
class TabState internal constructor(
  val id: TabId,
  initial: TabData,
  private val host: TabHost,
  startLive: Boolean,
) : ViewModelStoreOwner {
  @Suppress("LongParameterList")
  constructor(
    id: TabId,
    routes: List<Route>,
    block: TabId? = null,
    touched: Instant = Instant.fromEpochSeconds(0),
    later: Boolean = false,
    closedSource: List<String>? = null,
    mosaic: QueueMosaic? = null,
    gridTouched: Boolean = false,
  ) : this(
    id = id,
    initial = TabData(
      routes = routes,
      grid = gridTabState(
        top = routes.lastOrNull(),
        place = null,
        mosaic = mosaic,
        preview = null,
        gridTouched = gridTouched,
      ),
      touchedSeconds = touched.epochSeconds,
      touchedNanos = touched.nanosecondsOfSecond,
      laterFor = keptRoute(routes.lastOrNull())?.takeIf { later },
      closedSource = closedSource,
      block = block,
    ),
    host = DetachedTabHost,
    startLive = true,
  )

  private var slot by mutableStateOf<TabSlot>(
    if (startLive) LiveSlot(initial, NavBackStack<NavKey>().apply { addAll(initial.routes) }) else initial,
  )

  init {
    if (startLive) host.onMaterialized(this)
  }

  internal val isLive: Boolean get() = slot is LiveSlot

  internal fun materialize(): NavBackStack<NavKey> {
    val current = slot
    if (current is LiveSlot) return current.backStack
    val stack = NavBackStack<NavKey>().apply { addAll(current.data.routes) }
    slot = LiveSlot(current.data, stack)
    host.onMaterialized(this)
    return stack
  }

  internal fun passivate() {
    val current = slot as? LiveSlot ?: return
    val currentRoutes = current.backStack.filterIsInstance<Route>()
    slot = if (currentRoutes == current.data.routes) current.data else current.data.copy(routes = currentRoutes)
  }

  private inline fun updateData(change: (TabData) -> TabData): Boolean {
    val current = slot
    val next = change(current.data)
    if (next == current.data) return false
    when (current) {
      is LiveSlot -> current.data = next
      is TabData -> slot = next
    }
    return true
  }

  private inline fun updateStructure(change: (TabData) -> TabData) {
    if (updateData(change)) {
      host.observer.onStructureChange()
      host.observer.onChange()
    }
  }

  private inline fun <T> fromRoutes(onLive: (NavBackStack<NavKey>) -> T, onDormant: (List<Route>) -> T): T =
    when (val s = slot) {
      is LiveSlot -> onLive(s.backStack)
      is TabData -> onDormant(s.routes)
    }

  internal val tagNames: TagNameLookup get() = host.tagNames

  val backStack: NavBackStack<NavKey> get() = materialize()

  val addedIn: SessionId get() = slot.data.addedIn

  val refines: List<String>? get() = slot.data.refines

  val foundOn: FoundOn? get() = slot.data.foundOn

  var openedFrom: TabId?
    get() = slot.data.openedFrom
    internal set(value) {
      if (updateData { it.copy(openedFrom = value) }) host.observer.onChange()
    }

  var closedSource: List<String>?
    get() = slot.data.closedSource
    internal set(value) = updateStructure { it.copy(closedSource = value) }

  val kind: QueueKind get() = queueKind(top)

  val sourceKey: SourceKey? get() = fromRoutes(::sourceKeyOf, ::sourceKeyOf)

  val feed: Feed? get() = feedOf(top)

  val touched: Instant get() = slot.data.let { Instant.fromEpochSeconds(it.touchedSeconds, it.touchedNanos) }

  val keptAt: Instant? get() = keptAtFor(top)

  internal fun keptAtFor(top: Route?): Instant? {
    val route = keptRoute(top) ?: return null
    val data = slot.data
    return if (data.keptFor == route) Instant.fromEpochSeconds(data.keptAtSeconds, data.keptAtNanos) else null
  }

  private fun updateKept(now: Instant, forceKept: Boolean, clearLater: Boolean) {
    val current = slot.data
    val route = keptRoute(top)
    val stampKept = route != null && (forceKept || current.keptFor != route)
    val wasLater = clearLater && current.laterFor != null && route == current.laterFor
    val next = current.withKept(now, route.takeIf { stampKept }, clearLater)
    if (updateData { next }) {
      val keptChanged = wasLater || next.keptDiffersFrom(current)
      if (wasLater) host.observer.onLaterChange(this, false)
      if (keptChanged) host.observer.onKeptReset(this)
      host.observer.onChange()
    }
  }

  internal fun touch(now: Instant) = updateKept(now, forceKept = false, clearLater = false)

  internal fun keepAgain(now: Instant) = updateKept(now, forceKept = true, clearLater = true)

  val later: Boolean get() = isLaterFor(top)

  internal fun isLaterFor(top: Route?): Boolean {
    val laterFor = slot.data.laterFor ?: return false
    return keptRoute(top) == laterFor
  }

  internal fun markLater() {
    val route = keptRoute(top) ?: return
    if (slot.data.laterFor != route && updateData { it.copy(laterFor = route) }) {
      host.observer.onLaterChange(this, true)
      host.observer.onChange()
    }
  }

  fun seenSinceKept(seen: SeenStore, notBefore: Instant? = null): Boolean = seenSinceKept(top, seen, notBefore)

  internal fun seenSinceKept(top: Route?, seen: SeenStore, notBefore: Instant? = null): Boolean {
    val kept = keptAtFor(top)
    if (kept == null || !seen.known.value) return false
    val at = if (notBefore != null && notBefore > kept) notBefore else kept
    return when (top) {
      is Route.Post -> seen.seenSince(top.id, top.md5, at)
      is Route.Book -> seen.seenSince(bookSeenId(top.id), null, at)
      else -> false
    }
  }

  fun viewedSinceKept(seen: SeenStore): Boolean = viewedSinceKept(top, seen)

  internal fun viewedSinceKept(top: Route?, seen: SeenStore): Boolean = isLaterFor(top) || seenSinceKept(top, seen)

  private inline fun updateGrid(change: (GridTabState) -> GridTabState) {
    val current = slot.data.grid
    val next = change(current ?: GridTabState())
    if (next != current && (current != null || next != GridTabState())) {
      if (updateData { it.copy(grid = next) }) host.observer.onChange()
    }
  }

  private fun <T> topGridValue(pick: (GridTabState) -> Pair<Route.Grid, T>?): T? {
    val route = top as? Route.Grid ?: return null
    return slot.data.grid?.let(pick)?.takeIf { it.first == route }?.second
  }

  val place: GridPlace? get() = (top as? Route.Grid)?.let(::placeFor)

  fun reportPlace(route: Route.Grid, place: GridPlace?) =
    updateGrid { it.copy(placed = place?.let { p -> route to p }) }

  fun placeFor(route: Route.Grid): GridPlace? = slot.data.grid?.placed?.takeIf { it.first == route }?.second

  fun booksPlaceFor(route: Route.Books): BooksPlace? = slot.data.booksPlaced?.takeIf { it.first == route }?.second

  fun reportBooksPlace(route: Route.Books, place: BooksPlace?) {
    if (top == route && updateData { it.copy(booksPlaced = place?.let { p -> route to p }) }) host.observer.onChange()
  }

  val mosaic: QueueMosaic? get() = topGridValue(GridTabState::mosaicFor)

  fun reportMosaic(route: Route.Grid, mosaic: QueueMosaic) =
    updateGrid { it.copy(mosaicFor = route to mosaic) }

  val preview: SourcePreview? get() = topGridValue(GridTabState::previewFor)

  fun reportPreview(route: Route.Grid, preview: SourcePreview) {
    if (top == route) updateGrid { it.copy(previewFor = route to preview) }
  }

  var block: TabId?
    get() = slot.data.block
    internal set(value) = updateStructure { it.copy(block = value) }

  val head: TabId get() = block ?: id

  private var shown: ShownTabState? = null

  internal val hasShownState: Boolean get() = shown != null || slot.data.coveringRoutes.isNotEmpty()

  private fun shownState(): ShownTabState = shown ?: ShownTabState().also { shown = it }

  override val viewModelStore: ViewModelStore get() = shownState().viewModelStore

  fun entryOwner(contentKey: Any): ViewModelStoreOwner {
    val store = shownState().entryStores.getOrPut(contentKey) { ViewModelStore() }
    return object : ViewModelStoreOwner {
      override val viewModelStore = store
    }
  }

  fun clearEntry(contentKey: Any) {
    val state = shown ?: return
    state.entryStores.remove(contentKey)?.clear()
    state.described.remove(contentKey)
  }

  fun clear() {
    if (slot.data.coveringRoutes.isNotEmpty()) updateData { it.copy(coveringRoutes = emptySet()) }
    shown?.clear()
    shown = null
  }

  private var movedThroughGrid: Route.Grid? = null

  internal fun markMovedThrough() {
    (top as? Route.Grid)?.let { movedThroughGrid = it }
  }

  internal val topMovedThrough: Boolean get() = top != null && top == movedThroughGrid

  fun markTouched(route: Route.Grid) {
    if (route == top) updateGrid { it.copy(touchedGrid = route) }
  }

  fun isTouched(route: Route.Grid): Boolean =
    (route == top && route == slot.data.grid?.touchedGrid) || placeFor(route) != null

  val topIsTouchedGrid: Boolean get() = (top as? Route.Grid)?.let(::isTouched) == true

  internal val savedTouched: Boolean? get() = true.takeIf { topIsTouchedGrid && place == null }

  private inline fun editRoutes(
    editLive: (NavBackStack<NavKey>) -> NavKey?,
    editDormant: (List<Route>) -> Pair<Route?, List<Route>>,
  ) {
    val removed: NavKey?
    val remaining: List<NavKey>
    when (val current = slot) {
      is LiveSlot -> {
        removed = editLive(current.backStack)
        remaining = current.backStack
        current.data = current.data.copy(routes = current.backStack.filterIsInstance<Route>())
      }
      is TabData -> {
        val (r, nextRoutes) = editDormant(current.routes)
        removed = r
        remaining = nextRoutes
        slot = current.copy(routes = nextRoutes)
      }
    }
    if (removed != null) forget(removed, remaining)
    host.observer.onStructureChange()
    host.observer.onChange()
  }

  internal fun push(route: Route) = editRoutes(
    editLive = {
      it.add(route)
      null
    },
    editDormant = { null to (it + route) },
  )

  internal fun keepOnlyTop() {
    if (backStackSize <= 1) return
    editRoutes(
      editLive = { stack ->
        while (stack.size > 1) stack.removeAt(0)
        null
      },
      editDormant = { null to listOf(it.last()) },
    )
  }

  internal fun pop() = editRoutes(
    editLive = { it.removeAt(it.lastIndex) },
    editDormant = { it.last() to it.dropLast(1) },
  )

  internal fun replaceTop(route: Route) = editRoutes(
    editLive = { it.set(it.lastIndex, route) },
    editDormant = { it.last() to (it.dropLast(1) + route) },
  )

  internal fun changeSetting(route: Route.Grid) {
    val used = topIsTouchedGrid
    replaceTop(route)
    updateGrid { it.copy(placed = null, touchedGrid = route.takeIf { used }) }
  }

  private fun forget(route: NavKey, remaining: List<NavKey>) {
    if (route == slot.data.grid?.touchedGrid && route !in remaining) updateGrid { it.copy(touchedGrid = null) }
    if (route == slot.data.booksPlaced?.first && route !in remaining) updateData { it.copy(booksPlaced = null) }
    if (route == movedThroughGrid && route !in remaining) movedThroughGrid = null
    if (route in slot.data.coveringRoutes && route !in remaining) {
      updateData { it.copy(coveringRoutes = it.coveringRoutes - (route as Route)) }
    }
  }

  val chromeCovered: Boolean
    get() {
      val currentTop = top ?: return false
      if (currentTop.isLone) return true
      return currentTop in slot.data.coveringRoutes
    }

  fun coverChrome(route: Route, covers: Boolean) {
    val current = slot.data.coveringRoutes
    if (covers != (route in current)) {
      val next = if (covers) current + route else current - route
      updateData { it.copy(coveringRoutes = next) }
    }
  }

  fun describe(contentKey: Any, route: Route, shown: () -> TabDescription): Described =
    Described(route, shown).also { shownState().described[contentKey] = it }

  fun keepLastShown(contentKey: Any, registered: Described) {
    val map = shown?.described ?: return
    if (map[contentKey] === registered) map[contentKey] = registered.lastShown()
  }

  fun topContents(): TabContents? = shown?.described?.values?.lastOrNull { it.route == top }?.contents()

  fun allContents(): List<TabContents> = shown?.described?.values?.map { it.contents() }.orEmpty()

  internal val backStackSize: Int get() = fromRoutes({ it.size }, { it.size })

  internal fun routesSnapshot(): List<Route> = fromRoutes({ it.filterIsInstance<Route>() }, { it })

  val top: Route? get() = fromRoutes({ it.getOrNull(it.lastIndex) as? Route }, { it.lastOrNull() })

  internal val backsLikeALonePost: Boolean
    get() = backStackSize == 1 && top.let { it?.isLone == true || it is Route.BookSeries }

  private val titlePost: Route.Post? get() = untitledPost(top)

  internal val loadedTitle: String?
    get() = titlePost?.let { post -> slot.data.titleVersion.let { host.knownTitle(post.id) } }

  internal fun titleChanged(post: String) {
    if (titlePost?.id == post) titlesChanged()
  }

  internal fun titlesChanged() {
    updateData { it.copy(titleVersion = it.titleVersion + 1) }
    host.observer.onChange()
  }

  val title: String get() = tabTitle(top, loadedTitle, tagNames)

  internal val shortTitle: ShortSource? get() = shortTitle(top, tagNames)

  val refinedFrom: String?
    get() = refines?.takeIf { it.isNotEmpty() && backStackSize == 1 }?.let { sourceTitle(it, tagNames) }

  val untitled: Boolean get() = tabIsUntitled(top, loadedTitle)

  internal val savedForm: SavedTab
    get() = when (val current = slot) {
      is LiveSlot -> {
        val data = current.data
        val routes = current.backStack.filterIsInstance<Route>()
        if (routes == data.routes) {
          data.cachedSaved ?: buildSavedTab(data, routes).also { data.cachedSaved = it }
        } else {
          buildSavedTab(data, routes)
        }
      }
      is TabData -> current.cachedSaved ?: buildSavedTab(current, current.routes).also { current.cachedSaved = it }
    }

  private fun buildSavedTab(data: TabData, routes: List<Route>): SavedTab {
    val currentTop = routes.lastOrNull()
    val currentPlace = (currentTop as? Route.Grid)?.let(::placeFor)
    val currentMosaic = mosaic
    return SavedTab(
      id = id.value,
      routes = routes,
      block = data.block?.value,
      place = currentPlace,
      kind = queueKind(currentTop),
      touched = data.touchedSeconds,
      addedIn = data.addedIn.value,
      keptAt = keptAtFor(currentTop)?.epochSeconds,
      closedSource = data.closedSource,
      title = loadedTitle,
      mosaic = currentMosaic?.thumbs?.takeIf { it.isNotEmpty() },
      posts = currentMosaic?.posts,
      gridTouched = true.takeIf { topIsTouchedGrid && currentPlace == null },
      openedFrom = data.openedFrom?.value,
      refines = data.refines,
      preview = preview,
      foundOn = data.foundOn,
      later = true.takeIf { isLaterFor(currentTop) },
      booksPlace = (currentTop as? Route.Books)?.let(::booksPlaceFor),
    )
  }
}

internal fun untitledPost(top: Route?): Route.Post? = (top as? Route.Post)?.takeIf { it.label == null }

internal fun keptRoute(route: Any?): Route? = (route as? Route)?.takeIf { it.isLone }

internal fun queueKind(top: Route?): QueueKind = when (top) {
  is Route.Grid -> QueueKind.ofGrid(top.tags)
  is Route.Post -> QueueKind.KeptPost
  is Route.Books, is Route.BookSeries -> QueueKind.Source
  is Route.Book -> QueueKind.KeptBook
  null -> QueueKind.Other
}
