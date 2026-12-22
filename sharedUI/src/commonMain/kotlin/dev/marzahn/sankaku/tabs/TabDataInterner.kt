package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.queue.SessionId
import kotlin.time.Instant

internal class TabDataInterner {
  private val strings = HashMap<String, String>()
  private val tagLists = HashMap<List<String>, List<String>>()

  fun internNonNull(value: String): String = strings.getOrPut(value) { value }

  fun intern(value: String?): String? = value?.let(::internNonNull)

  fun internTags(tags: List<String>): List<String> {
    if (tags.isEmpty()) return emptyList()
    return tagLists.getOrPut(tags) {
      if (tags.size == 1) listOf(internNonNull(tags[0])) else tags.map(::internNonNull)
    }
  }

  fun compactRoutes(routes: List<Route>): List<Route> =
    if (routes.size == 1) listOf(internRoute(routes[0])) else routes.map(::internRoute)

  fun restoredTabData(tab: SavedTab, now: Instant): TabData {
    val routes = compactRoutes(tab.routes)
    val top = routes.lastOrNull()
    val kept = keptRoute(top)
    val mosaic = QueueMosaic.restored(tab.mosaic, tab.posts)
    return TabData(
      routes = routes,
      grid = gridTabState(top, tab.place, mosaic, tab.preview, tab.gridTouched == true),
      touchedSeconds = tab.touched ?: now.epochSeconds,
      touchedNanos = if (tab.touched == null) now.nanosecondsOfSecond else 0,
      keptFor = kept?.takeIf { tab.keptAt != null },
      keptAtSeconds = tab.keptAt ?: 0L,
      keptAtNanos = 0,
      laterFor = kept?.takeIf { tab.later == true },
      block = intern(tab.block)?.let(::TabId),
      addedIn = SessionId(internNonNull(tab.addedIn ?: SessionId.EARLIER.value)),
      openedFrom = intern(tab.openedFrom)?.let(::TabId),
      closedSource = tab.closedSource?.let(::internTags),
      refines = tab.refines?.let(::internTags),
      foundOn = tab.foundOn,
      booksPlaced = tab.booksPlace?.let { place -> (top as? Route.Books)?.to(place) },
    )
  }

  private fun internRoute(route: Route): Route = when (route) {
    is Route.Post -> route.copy(
      originTags = internTags(route.originTags),
      label = intern(route.label),
      rating = intern(route.rating),
    )
    is Route.Grid -> route.copy(tags = internTags(route.tags), at = intern(route.at))
    is Route.Books -> Route.Books(internTags(route.tags))
    is Route.BookSeries -> Route.BookSeries(route.id, route.title, internTags(route.tags))
    is Route.Book -> route.copy(rating = intern(route.rating))
  }
}
