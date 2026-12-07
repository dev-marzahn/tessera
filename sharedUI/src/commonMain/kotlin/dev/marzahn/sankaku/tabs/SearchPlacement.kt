package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.Feed
import dev.marzahn.sankaku.data.SearchTags
import dev.marzahn.sankaku.isBooks
import dev.marzahn.sankaku.isLone
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.queue.SourceKey
import kotlin.time.Clock

sealed interface SearchPlacement {
  data object AlreadyThere : SearchPlacement

  data class AtSource(val source: TabState) : SearchPlacement

  data object InFront : SearchPlacement

  data object InTab : SearchPlacement
}

internal enum class Arrival { Opened, Back, GoTo }

internal data class FrontPlacement(
  val route: Route,
  val before: TabId,
  val taken: TakenBack?,
  val wayBack: TabId,
  val arrival: Arrival,
  val openedFrom: TabId?,
  val refines: List<String>?,
  val foundOn: FoundOn?,
)

internal sealed interface BooksPlacement {
  data object AlreadyThere : BooksPlacement

  data object PopTo : BooksPlacement

  data object Push : BooksPlacement

  data class AtSource(val source: TabState) : BooksPlacement

  data class InFront(val plan: FrontPlacement) : BooksPlacement
}

internal class SearchPlacer(
  private val queue: () -> List<TabState>,
  private val pinnedFeeds: () -> List<Feed>,
  private val returns: Map<TabId, TabId>,
  private val clock: Clock,
) {
  fun placement(from: TabState, route: Route.Grid): SearchPlacement {
    val source = openSource(route)
    return when {
      source === from -> SearchPlacement.AlreadyThere
      source != null -> SearchPlacement.AtSource(source)
      holdsItsPlace(from, route) -> SearchPlacement.InFront
      else -> SearchPlacement.InTab
    }
  }

  fun inFront(from: TabState, route: Route, fromItem: Boolean = false, typed: Boolean = false): FrontPlacement {
    val all = queue()
    val index = all.indexOfFirst { it.id == from.id }
    require(index >= 0) { "Active tab is not in the queue" }
    val taken = closedBlockFor(all, route)
    val anchor = all[blockStart(all, index)].id
    val fromOwnBlock = taken?.holds(from.id) == true
    val wayBack = if (fromOwnBlock) {
      taken.from?.let { returnFor(all, it) } ?: from
    } else {
      from
    }
    return FrontPlacement(
      route = route,
      before = anchor,
      taken = taken,
      wayBack = wayBack.id,
      arrival = if (fromItem) Arrival.Opened else Arrival.GoTo,
      openedFrom = from.id.takeIf { fromItem },
      refines = if (fromItem && route is Route.Grid) (from.top as? Route.Grid)?.tags?.takeIf { changes(it, route.tags) } else null,
      foundOn = if (fromItem) foundOnFor(from, route, typed) else null,
    )
  }

  fun books(from: TabState, route: Route, typed: Boolean = false): BooksPlacement {
    if (from.top == route) return BooksPlacement.AlreadyThere
    val source = openSource(route)
    return when {
      source === from -> if (route in from.backStack) BooksPlacement.PopTo else BooksPlacement.Push
      source != null -> BooksPlacement.AtSource(source)
      from.top?.isBooks == true && keptPostsOf(from) == 0 && closedBlockIn(queue(), route).isEmpty() -> BooksPlacement.Push
      else -> BooksPlacement.InFront(inFront(from, route, fromItem = true, typed = typed))
    }
  }

  fun returnFor(all: List<TabState>, head: TabId): TabState? =
    returns[head]?.let { id -> all.firstOrNull { it.id == id } }?.takeIf { it.head != head }

  fun foundOnFor(from: TabState, route: Route?, typed: Boolean = false): FoundOn? {
    if (typed || sourceKeyOf(route) == null) return null
    val shownPost = from.top?.isLone == true || from.chromeCovered
    val search = when {
      from.kind == QueueKind.Source -> sourceSearch(from.top)
      from.kind == QueueKind.Feed -> sourceSearch(from.top)?.takeIf { shownPost }
      from.kind.isKept -> sourceOf(from)?.let { source ->
        sourceSearch(source.top)?.takeIf { source.kind == QueueKind.Source || source.kind == QueueKind.Feed }
      } ?: from.closedSource
      else -> null
    } ?: return null
    val source = searchSource(search)
    val feed = source is Route.Grid && QueueKind.ofGrid(source.tags) == QueueKind.Feed
    if (!feed && sourceKeyOf(source) == null) return null
    val way = if (shownPost) FindWay.Post else FindWay.Grid
    return FoundOn(search, way, clock.now().epochSeconds)
  }

  fun sourceOf(tab: TabState): TabState? {
    if (!tab.kind.isKept) return null
    val head = tab.block ?: return null
    return queue().firstOrNull { it.id == head }?.takeIf { headsKeptPosts(it.kind) }
  }

  private fun holdsItsPlace(tab: TabState, route: Route): Boolean =
    tab.top?.isLone == true || tab.top?.isBooks == true || used(tab) || isFeedItem(tab) || closedBlockIn(queue(), route).isNotEmpty()

  private fun changes(parent: List<String>, tags: List<String>): Boolean {
    val kept = parent.filterNot(SearchTags::isFilter).map { it.lowercase() }.toSet()
    return tags.any { !SearchTags.isFilter(it) && it.lowercase() in kept }
  }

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
