package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.Feed
import dev.marzahn.sankaku.isBooks
import dev.marzahn.sankaku.isLone
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.queue.SourceKey

sealed interface SearchPlacement {
  data object AlreadyThere : SearchPlacement

  data class AtSource(val source: TabState) : SearchPlacement

  data object InFront : SearchPlacement

  data object InTab : SearchPlacement
}

internal class SearchPlacer(private val queue: () -> List<TabState>, private val pinnedFeeds: () -> List<Feed>) {
  fun placement(from: TabState, route: Route.Grid): SearchPlacement {
    val source = openSource(route)
    return when {
      source === from -> SearchPlacement.AlreadyThere
      source != null -> SearchPlacement.AtSource(source)
      holdsItsPlace(from, route) -> SearchPlacement.InFront
      else -> SearchPlacement.InTab
    }
  }

  private fun holdsItsPlace(tab: TabState, route: Route): Boolean =
    tab.top?.isLone == true || tab.top?.isBooks == true || used(tab) || isFeedItem(tab) || closedBlockIn(queue(), route).isNotEmpty()

  fun used(tab: TabState): Boolean = tab.topIsTouchedGrid || keptPostsOf(tab) > 0

  fun keptPostsOf(tab: TabState): Int = queue().count { it.block == tab.id && it !== tab }

  fun openSource(route: Route?): TabState? {
    if (route is Route.Grid && queueKind(route) == QueueKind.Feed) return QueueKind.feedOf(route.tags)?.let(::feedFor)
    return sourceKeyOf(route)?.let(::sourceFor)
  }

  fun exactSourceFor(route: Route): TabState? = sourceKeyOf(route)?.let(::sourceFor)?.takeIf { searchesExactly(it.top, route) }

  fun sourceFor(key: SourceKey): TabState? = queue().firstOrNull { it.sourceKey == key }

  fun feedFor(feed: Feed): TabState? = queue().firstOrNull { it.feed == feed }

  fun isFeedItem(tab: TabState): Boolean = tab.feed?.let { it in pinnedFeeds() && feedFor(it) === tab } == true
}
