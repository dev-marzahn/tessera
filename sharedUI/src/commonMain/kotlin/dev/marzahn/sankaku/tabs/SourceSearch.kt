package dev.marzahn.sankaku.tabs

import androidx.navigation3.runtime.NavKey
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.Feed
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

internal fun feedOf(route: Route?): Feed? = (route as? Route.Grid)?.let { QueueKind.feedOf(it.tags) }

internal fun sourceKeyOf(route: NavKey?): SourceKey? = when (route) {
  is Route.Grid -> if (QueueKind.ofGrid(route.tags) == QueueKind.Source) SourceKey.of(route.tags) else null
  is Route.Books -> SourceKey.of(listOf(BOOKS_SEARCH) + route.tags)
  else -> null
}

internal fun sourceKeyOf(routes: List<NavKey>): SourceKey? = when (val shown = routes.lastOrNull()) {
  is Route.BookSeries -> routes.lastOrNull { it is Route.Books }?.let(::sourceKeyOf)
  else -> sourceKeyOf(shown)
}

internal sealed interface HeadSearch {
  data class OfSource(val key: SourceKey) : HeadSearch

  data class OfFeed(val feed: Feed) : HeadSearch
}

internal fun headSearch(route: Route?): HeadSearch? =
  feedOf(route)?.let(HeadSearch::OfFeed) ?: sourceKeyOf(route)?.let(HeadSearch::OfSource)

internal fun sameSearch(shown: Route?, asked: Route.Grid): Boolean =
  shown is Route.Grid && headSearch(asked)?.let { it == headSearch(shown) } == true

internal fun searchesExactly(shown: Route?, asked: Route): Boolean {
  val searched = sourceSearch(shown) ?: return false
  return exactSearch(searched) == exactSearch(sourceSearch(asked).orEmpty())
}

private fun exactSearch(tags: List<String>): Set<String> =
  tags.map { it.trim().lowercase() }.filterTo(mutableSetOf()) { it.isNotEmpty() }

internal const val BOOKS_SEARCH = ":books"

internal fun bookSeenId(bookId: String): String = "book:$bookId"
