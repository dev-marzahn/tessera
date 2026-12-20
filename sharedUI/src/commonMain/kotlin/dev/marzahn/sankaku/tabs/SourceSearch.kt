package dev.marzahn.sankaku.tabs

import androidx.navigation3.runtime.NavKey
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.queue.SourceKey

internal fun sourceSearch(route: Route?): List<String>? = when (route) {
  is Route.Grid -> route.tags
  is Route.Books -> listOf(BOOKS_SEARCH) + route.tags
  is Route.BookSeries -> listOf(BOOKS_SEARCH) + route.tags
  else -> null
}

internal fun searchSource(search: List<String>): Route =
  if (search.firstOrNull() == BOOKS_SEARCH) Route.Books(search.drop(1)) else Route.Grid(search)

internal fun sourceKeyOf(route: NavKey?): SourceKey? = when (route) {
  is Route.Grid -> if (QueueKind.ofGrid(route.tags) == QueueKind.Source) SourceKey.of(route.tags) else null
  is Route.Books -> SourceKey.of(listOf(BOOKS_SEARCH) + route.tags)
  else -> null
}

internal fun sourceKeyOf(routes: List<NavKey>): SourceKey? = when (val shown = routes.lastOrNull()) {
  is Route.BookSeries -> routes.lastOrNull { it is Route.Books }?.let(::sourceKeyOf)
  else -> sourceKeyOf(shown)
}

internal fun sameSearch(shown: Route?, asked: Route.Grid): Boolean {
  if (shown !is Route.Grid) return false
  val kind = QueueKind.ofGrid(asked.tags)
  return when {
    QueueKind.ofGrid(shown.tags) != kind -> false
    kind == QueueKind.Feed -> QueueKind.feedOf(shown.tags) == QueueKind.feedOf(asked.tags)
    else -> sourceKeyOf(asked)?.let { it == sourceKeyOf(shown) } == true
  }
}

internal fun searchesExactly(shown: Route?, asked: Route): Boolean {
  val searched = sourceSearch(shown) ?: return false
  return exactSearch(searched) == exactSearch(sourceSearch(asked).orEmpty())
}

private fun exactSearch(tags: List<String>): Set<String> =
  tags.map { it.trim().lowercase() }.filterTo(mutableSetOf()) { it.isNotEmpty() }

internal const val BOOKS_SEARCH = ":books"

internal fun bookSeenId(bookId: String): String = "book:$bookId"
