package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.PostStateStore
import dev.marzahn.sankaku.data.PostType
import dev.marzahn.sankaku.data.PostsRepository
import dev.marzahn.sankaku.queue.KeptPost
import dev.marzahn.sankaku.queue.KeptPostStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf

class TabPost(
  val favourited: Boolean,
  val lowercaseTags: List<String>,
  val rating: String? = null,
  val type: PostType? = null,
)

fun interface TabPosts {
  fun of(ids: Set<String>): Flow<Map<String, TabPost>>

  companion object {
    val None = TabPosts { flowOf(emptyMap()) }
  }
}

class CachedTabPosts(
  private val posts: PostsRepository,
  private val state: PostStateStore,
  private val store: KeptPostStore,
) : TabPosts {
  override fun of(ids: Set<String>) = combine(state.overrides, store.posts) { overrides, kept ->
    val cached = posts.cachedPosts(ids)
    ids.mapNotNull { id ->
      val post = cached[id]
      val known = post?.let(KeptPost::of)?.over(kept[id]) ?: kept[id]
      val favourited = overrides[id]?.isFavourited ?: post?.isFavorited
      if (known == null && favourited == null) return@mapNotNull null
      id to TabPost(favourited == true, known?.lowercaseTags.orEmpty(), known?.rating, known?.type)
    }.toMap()
  }
}

internal fun Map<String, TabPost>.postOf(tab: TabState): TabPost? = (tab.top as? Route.Post)?.let { get(it.id) }

@Composable
internal fun TabPosts.rememberOpenPosts(
  controller: TabsController,
  tabs: List<TabState>,
  closed: List<ClosedTab> = emptyList(),
): State<Map<String, TabPost>> {
  val ids = remember(tabs, closed) { controller.openPosts(tabs) + closed.postIds() }
  return remember(this, ids) { of(ids) }.collectAsStateWithLifecycle(emptyMap())
}

internal fun matchesFind(query: String, tab: TabState, post: TabPost?): Boolean {
  val words = query.lowercase().split(' ', '_').filter { it.isNotEmpty() }
  if (words.isEmpty()) return true
  val searched = when (val top = tab.top) {
    is Route.Grid -> top.tags
    is Route.Post -> top.originTags
    is Route.Books -> top.tags
    is Route.BookSeries -> top.tags
    else -> emptyList()
  }
  val titleAndSearch = (searched + tab.title).map(String::lowercase)
  val postTags = post?.lowercaseTags.orEmpty()
  return words.all { word -> titleAndSearch.any { word in it } || postTags.any { word in it } }
}
