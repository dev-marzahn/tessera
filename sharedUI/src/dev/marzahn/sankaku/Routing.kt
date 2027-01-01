package dev.marzahn.sankaku

import androidx.navigation3.runtime.NavKey
import dev.marzahn.sankaku.data.SearchTags
import dev.marzahn.sankaku.tabs.SearchPlacement
import dev.marzahn.sankaku.tabs.TabState
import dev.marzahn.sankaku.tabs.TabsController
import dev.marzahn.sankaku.tabs.TabsController.BackStep
import dev.marzahn.sankaku.tabs.closeBackSaying
import dev.marzahn.sankaku.tabs.countedPosition
import dev.marzahn.sankaku.tabs.sameSearch
import dev.marzahn.sankaku.tabs.searchesExactly
import dev.marzahn.sankaku.tabs.settingsDiffering
import dev.marzahn.sankaku.tabs.sourceKeyOf
import dev.marzahn.sankaku.tabs.sourceTitle
import dev.marzahn.sankaku.ui.Messages
import dev.marzahn.sankaku.ui.components.alreadySpoken
import kotlinx.serialization.Serializable

@Serializable
sealed interface Route : NavKey {
  @Serializable
  data class Grid(val tags: List<String>, val at: String? = null) : Route

  @Serializable
  data class Post(
    val id: String,
    val md5: String?,
    val originTags: List<String>,
    val label: String? = null,
    val rating: String? = null,
  ) : Route

  @Serializable
  data class Books(val tags: List<String> = emptyList()) : Route

  @Serializable
  data class BookSeries(val id: String, val title: String, val tags: List<String> = emptyList()) : Route

  @Serializable
  data class Book(
    val id: String,
    val title: String? = null,
    val cover: String? = null,
    val rating: String? = null,
  ) : Route
}

val Route.isBooks: Boolean get() = this is Route.Books || this is Route.BookSeries

val Route.isLone: Boolean get() = this is Route.Post || this is Route.Book

val Route.searchTags: List<String>
  get() = SearchTags.filtersFirst(
    when (this) {
      is Route.Grid -> tags
      is Route.Post -> originTags
      is Route.Books -> tags
      is Route.BookSeries -> tags
      else -> emptyList()
    },
  )

interface Navigator {
  fun goTo(route: Route)

  fun goToTyped(route: Route) = goTo(route)

  fun goBack()

  fun replaceTop(route: Route)

  fun openInNewTab(route: Route): Int?
}

class TabsNavigator(private val tabs: TabsController, private val messages: Messages? = null) : Navigator {
  private fun openElsewhere(route: Route): TabState? =
    sourceKeyOf(route)?.let(tabs::sourceFor)?.takeIf { it !== tabs.activeTab }

  private fun alreadySaying(source: TabState, asked: Route): String? {
    val index = tabs.tabs.value.indexOf(source).takeIf { it >= 0 } ?: return null
    val where = alreadySpoken(existingPosition(tabs.tabs.value, index))
    val differing = settingsDiffering(source.top?.searchTags.orEmpty(), asked.searchTags)
    return when {
      differing.isNotEmpty() -> (listOf(where) + differing).joinToString(" · ")
      searchesExactly(source.top, asked) -> where
      else -> null
    }
  }

  private fun sayAlready(source: TabState?, asked: Route) {
    source?.let { alreadySaying(it, asked) }?.let { messages?.show(it) }
  }

  override fun goTo(route: Route) = goTo(route, typed = false)

  override fun goToTyped(route: Route) {
    if (route is Route.Grid && sameSearch(tabs.activeTab.top, route)) {
      tabs.changeSetting(route)
    } else {
      goTo(route, typed = true)
    }
  }

  private fun goTo(route: Route, typed: Boolean) {
    when (route) {
      is Route.Grid -> {
        val elsewhere = openElsewhere(route)
        val shown = tabs.activeTab.top
        when (tabs.search(route, typed)) {
          SearchPlacement.AlreadyThere ->
            if (shown != route) messages?.show("Already searching ${sourceTitle(route.tags)}")
          else -> sayAlready(elsewhere, route)
        }
      }
      is Route.Post -> tabs.openLone(route)
      is Route.Book -> tabs.openLone(route)
      is Route.Books, is Route.BookSeries -> {
        val elsewhere = openElsewhere(route)
        tabs.openBooks(route, typed)
        sayAlready(elsewhere, route)
      }
    }
  }

  override fun goBack() {
    val tab = tabs.activeTab
    val leftTheTab = when (tabs.backStep()) {
      BackStep.InItem -> {
        tab.pop()
        false
      }
      BackStep.Return -> tabs.backReturn(tab.id)
      BackStep.CloseToOpener -> tabs.closeBackSaying(tab.id, messages)
      BackStep.ToPrevious -> tabs.backToPrevious()
      null -> false
    }
    if (!leftTheTab) tabs.touch(tab.id)
  }

  override fun replaceTop(route: Route) {
    tabs.activeTab.replaceTop(route)
    tabs.touchActive()
  }

  override fun openInNewTab(route: Route): Int? {
    if (route.isLone) {
      tabs.indexOfLone(route)?.let { index ->
        tabs.keepAgain(tabs.tabs.value[index].id)
        return existingPosition(tabs.tabs.value, index)
      }
      tabs.openInBlock(listOf(route))
    } else {
      val elsewhere = openElsewhere(route)
      tabs.open(route, background = true)?.let { source ->
        if (elsewhere === source) sayAlready(source, route)
        return existingPosition(tabs.tabs.value, tabs.tabs.value.indexOf(source))
      }
    }
    return null
  }
}

internal fun existingPosition(tabs: List<TabState>, index: Int): Int = countedPosition(tabs, index).coerceAtLeast(1)
