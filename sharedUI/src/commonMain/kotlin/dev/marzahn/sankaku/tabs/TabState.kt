package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.Feed
import dev.marzahn.sankaku.data.GridPlace
import dev.marzahn.sankaku.isLone
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.queue.SessionId
import dev.marzahn.sankaku.queue.SourceKey
import dev.marzahn.sankaku.ui.components.ShortSource
import kotlin.time.Instant

@JvmInline
value class TabId(val value: String)

private data class TabMeta(
  val touched: Instant,
  val openedFrom: TabId?,
  val closedSource: List<String>?,
)

private data class GridTabState(
  val placed: Pair<Route.Grid, GridPlace>? = null,
  val mosaicFor: Pair<Route.Grid, QueueMosaic>? = null,
  val previewFor: Pair<Route.Grid, SourcePreview>? = null,
  val touchedGrid: Route.Grid? = null,
)

private class ShownTabState {
  val viewModelStore = ViewModelStore()
  val entryStores = mutableMapOf<Any, ViewModelStore>()
  val described = mutableMapOf<Any, Described>()
  var coveringRoutes by mutableStateOf(emptySet<Route>())

  fun forget(route: NavKey, backStack: List<NavKey>) {
    if (route in coveringRoutes && route !in backStack) coveringRoutes = coveringRoutes - (route as Route)
  }

  fun clear() {
    entryStores.values.forEach { it.clear() }
    entryStores.clear()
    described.clear()
    coveringRoutes = emptySet()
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

class TabState(
  val id: TabId,
  routes: List<Route>,
  block: TabId? = null,
  place: GridPlace? = null,
  addedIn: SessionId = SessionId.EARLIER,
  touched: Instant = Instant.fromEpochSeconds(0),
  keptAt: Instant? = null,
  closedSource: List<String>? = null,
  private val loadedTitles: (String) -> String? = { null },
  mosaic: QueueMosaic? = null,
  gridTouched: Boolean = false,
  internal val tagNames: TagNameLookup = NoTagNames,
  openedFrom: TabId? = null,
  val refines: List<String>? = null,
  preview: SourcePreview? = null,
  val foundOn: FoundOn? = null,
  later: Boolean = false,
  private val observer: TabObserver = TabObserver.None,
) : ViewModelStoreOwner {
  val backStack: NavBackStack<NavKey> = NavBackStack<NavKey>().apply { addAll(routes) }

  private val titleVersion = mutableIntStateOf(0)

  private var meta by mutableStateOf(TabMeta(touched, openedFrom, closedSource))

  private fun updateMeta(change: (TabMeta) -> TabMeta) {
    val next = change(meta)
    if (next != meta) {
      meta = next
      observer.onChange()
    }
  }

  var openedFrom: TabId?
    get() = meta.openedFrom
    internal set(value) = updateMeta { it.copy(openedFrom = value) }

  var closedSource: List<String>?
    get() = meta.closedSource
    internal set(value) {
      if (meta.closedSource != value) {
        updateMeta { it.copy(closedSource = value) }
        observer.onStructureChange()
      }
    }

  val kind: QueueKind get() = queueKind(top)

  val sourceKey: SourceKey? get() = sourceKeyOf(backStack)

  val feed: Feed? get() = (top as? Route.Grid)?.takeIf { kind == QueueKind.Feed }?.let { QueueKind.feedOf(it.tags) }

  val addedIn: SessionId = addedIn

  val touched: Instant get() = meta.touched

  private var kept by mutableStateOf(keptRoute(routes.lastOrNull())?.let { route -> keptAt?.let { route to it } })

  val keptAt: Instant? get() = keptAtFor(top)

  internal fun keptAtFor(top: Route?): Instant? =
    keptRoute(top)?.let { route -> kept?.takeIf { it.first == route }?.second }

  internal fun touch(now: Instant) {
    var changed = false
    if (meta.touched != now) {
      meta = meta.copy(touched = now)
      changed = true
    }
    val route = keptRoute(top)
    if (route != null && kept?.first != route) {
      kept = route to now
      observer.onKeptReset(this)
      changed = true
    }
    if (changed) observer.onChange()
  }

  internal fun keepAgain(now: Instant) {
    val nextKept = keptRoute(top)?.let { it to now } ?: kept
    val wasLater = laterFor != null && keptRoute(top) == laterFor
    if (meta.touched != now || kept != nextKept || laterFor != null) {
      val keptChanged = kept != nextKept || wasLater
      meta = meta.copy(touched = now)
      kept = nextKept
      laterFor = null
      if (wasLater) observer.onLaterChange(this, false)
      if (keptChanged) observer.onKeptReset(this)
      observer.onChange()
    }
  }

  private var laterFor by mutableStateOf(keptRoute(routes.lastOrNull())?.takeIf { later })

  val later: Boolean get() = isLaterFor(top)

  internal fun isLaterFor(top: Route?): Boolean = laterFor != null && keptRoute(top) == laterFor

  internal fun markLater() {
    val route = keptRoute(top) ?: return
    if (laterFor != route) {
      laterFor = route
      observer.onLaterChange(this, true)
      observer.onChange()
    }
  }

  fun seenSinceKept(seen: SeenStore, notBefore: Instant? = null): Boolean = seenSinceKept(top, seen, notBefore)

  internal fun seenSinceKept(top: Route?, seen: SeenStore, notBefore: Instant? = null): Boolean {
    val kept = keptAtFor(top) ?: return false
    val at = if (notBefore != null && notBefore > kept) notBefore else kept
    return when (top) {
      is Route.Post -> seen.seenSince(top.id, top.md5, at)
      is Route.Book -> seen.seenSince(bookSeenId(top.id), null, at)
      else -> false
    }
  }

  fun viewedSinceKept(seen: SeenStore): Boolean = viewedSinceKept(top, seen)

  internal fun viewedSinceKept(top: Route?, seen: SeenStore): Boolean = isLaterFor(top) || seenSinceKept(top, seen)

  private var grid by mutableStateOf(
    (routes.lastOrNull() as? Route.Grid)
      ?.takeIf { place != null || mosaic != null || preview != null || gridTouched }
      ?.let { route ->
        GridTabState(
          placed = place?.let { route to it },
          mosaicFor = mosaic?.let { route to it },
          previewFor = preview?.let { route to it },
          touchedGrid = route.takeIf { gridTouched },
        )
      },
  )

  private fun updateGrid(change: (GridTabState) -> GridTabState) {
    val current = grid
    val next = change(current ?: GridTabState())
    if (next != current && (current != null || next != GridTabState())) {
      grid = next
      observer.onChange()
    }
  }

  val place: GridPlace? get() = (top as? Route.Grid)?.let(::placeFor)

  fun reportPlace(route: Route.Grid, place: GridPlace?) =
    updateGrid { it.copy(placed = place?.let { p -> route to p }) }

  fun placeFor(route: Route.Grid): GridPlace? = grid?.placed?.takeIf { it.first == route }?.second

  val mosaic: QueueMosaic?
    get() = (top as? Route.Grid)?.let { route -> grid?.mosaicFor?.takeIf { it.first == route }?.second }

  fun reportMosaic(route: Route.Grid, mosaic: QueueMosaic) =
    updateGrid { it.copy(mosaicFor = route to mosaic) }

  val preview: SourcePreview?
    get() = (top as? Route.Grid)?.let { route -> grid?.previewFor?.takeIf { it.first == route }?.second }

  fun reportPreview(route: Route.Grid, preview: SourcePreview) {
    if (top == route) updateGrid { it.copy(previewFor = route to preview) }
  }

  private var _block by mutableStateOf(block)
  var block: TabId?
    get() = _block
    internal set(value) {
      if (_block != value) {
        _block = value
        observer.onStructureChange()
        observer.onChange()
      }
    }

  val head: TabId get() = block ?: id
  private var shown: ShownTabState? by mutableStateOf(null)

  internal val hasShownState: Boolean get() = shown != null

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

  fun isTouched(route: Route.Grid): Boolean = (route == top && route == grid?.touchedGrid) || placeFor(route) != null

  val topIsTouchedGrid: Boolean
    get() = (top as? Route.Grid)?.let(::isTouched) == true

  internal val savedTouched: Boolean? get() = true.takeIf { topIsTouchedGrid && place == null }

  private inline fun mutateBackStack(change: (NavBackStack<NavKey>) -> Unit) {
    change(backStack)
    observer.onStructureChange()
    observer.onChange()
  }

  internal fun push(route: Route) = mutateBackStack { it.add(route) }

  internal fun keepOnlyTop() {
    if (backStackSize <= 1) return
    mutateBackStack { stack -> while (stack.size > 1) stack.removeAt(0) }
  }

  internal fun pop() = mutateBackStack { stack -> forget(stack.removeAt(stack.lastIndex)) }

  internal fun replaceTop(route: Route) = mutateBackStack { stack -> forget(stack.set(stack.lastIndex, route)) }

  internal fun changeSetting(route: Route.Grid) {
    val used = topIsTouchedGrid
    replaceTop(route)
    updateGrid { it.copy(placed = null, touchedGrid = route.takeIf { used }) }
  }

  private fun forget(route: NavKey) {
    if (route == grid?.touchedGrid && route !in backStack) updateGrid { it.copy(touchedGrid = null) }
    if (route == movedThroughGrid && route !in backStack) movedThroughGrid = null
    shown?.forget(route, backStack)
  }

  val chromeCovered: Boolean get() = top?.isLone == true || (top != null && top in shown?.coveringRoutes.orEmpty())

  fun coverChrome(route: Route, covers: Boolean) {
    val current = shown?.coveringRoutes.orEmpty()
    if (covers != (route in current)) {
      shownState().coveringRoutes = if (covers) current + route else current - route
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

  internal val backStackSize: Int get() = backStack.size

  internal fun routesSnapshot(): List<Route> = backStack.filterIsInstance<Route>()

  val top: Route? get() = backStack.getOrNull(backStack.lastIndex) as? Route

  private val titlePost: Route.Post? get() = (top as? Route.Post)?.takeIf { it.label == null }

  internal val loadedTitle: String?
    get() = titlePost?.let { post -> titleVersion.intValue.let { loadedTitles(post.id) } }

  internal fun titleChanged(post: String) {
    if (titlePost?.id == post) titlesChanged()
  }

  internal fun titlesChanged() {
    titleVersion.intValue++
    observer.onChange()
  }

  val title: String get() = tabTitle(top, loadedTitle, tagNames)

  internal val shortTitle: ShortSource? get() = shortTitle(top, tagNames)

  val refinedFrom: String?
    get() = refines?.takeIf { it.isNotEmpty() && backStackSize == 1 }?.let { sourceTitle(it, tagNames) }

  val untitled: Boolean get() = tabIsUntitled(top, loadedTitle)

  internal val savedForm: SavedTab by derivedStateOf(::savedTab)

  private fun savedTab(): SavedTab {
    val routes = routesSnapshot()
    return SavedTab(
      id.value,
      routes,
      block?.value,
      place,
      kind = kind,
      touched = touched.epochSeconds,
      addedIn = addedIn.value,
      keptAt = keptAt?.epochSeconds,
      closedSource = closedSource,
      title = loadedTitle,
      mosaic = mosaic?.thumbs?.takeIf { it.isNotEmpty() },
      posts = mosaic?.posts,
      gridTouched = savedTouched,
      openedFrom = openedFrom?.value,
      refines = refines,
      preview = preview,
      foundOn = foundOn,
      later = true.takeIf { later },
    )
  }
}

internal fun keptRoute(route: Any?): Route? = (route as? Route)?.takeIf { it.isLone }

internal fun queueKind(top: Route?): QueueKind = when (top) {
  is Route.Grid -> QueueKind.ofGrid(top.tags)
  is Route.Post -> QueueKind.KeptPost
  is Route.Books, is Route.BookSeries -> QueueKind.Source
  is Route.Book -> QueueKind.KeptBook
  null -> QueueKind.Other
}
