package dev.marzahn.sankaku.demo

import dev.marzahn.sankaku.tabs.QueueThumb
import dev.marzahn.sankaku.tabs.SavedTab
import java.io.File

data class QueueSeed(
  val keptCount: Int,
  val media: SeedMedia = SeedMedia.Bundled,
  val use: SeedUse = SeedUse.Fresh,
) {
  init {
    require(keptCount > 0) { "keptCount must be positive" }
  }

  internal val marker: String get() = "v${use.contentVersion}:${media.marker}:$keptCount:$use"
}

internal class KeptPost(val index: Int, original: DemoPost) {
  val post: DemoPost = original.copy(id = "$ID_PREFIX$index-${original.media}", seedIndex = index)

  companion object {
    const val ID_PREFIX = "demo-seed-"
  }
}

internal class SeedSource(val tags: List<String>, val kept: List<KeptPost>)

internal class SeedSearch(val tags: List<String>, val foundOn: List<String>?)

enum class SeedUse(
  internal val contentVersion: Int,
  private val postsPerSource: List<Int>,
  private val searches: List<List<String>>,
  internal val laterSearches: List<SeedSearch>,
  internal val fadedSearches: List<List<String>>,
) {
  Fresh(
    contentVersion = 2,
    postsPerSource = postsPerFreshSource,
    searches = listOf(emptyList<String>()) + tagNames.map(::listOf),
    laterSearches = emptyList(),
    fadedSearches = emptyList(),
  ) {
    override fun openTab(tabCount: Int) = 1

    override fun browsed(tab: SavedTab, source: SeedSource) = tab

    override fun cacheHome(scratch: File, files: File) = scratch

    override fun writeHistory(history: HeavyUseFiles) = Unit
  },
  Heavy(
    contentVersion = 3,
    postsPerSource = postsPerHeavySource,
    searches = popularTagPairs(),
    laterSearches = searchesInQueueOrder(heavyFindDepths),
    fadedSearches = List(FADED_SOURCES) { learntSearch(heavyFindDepths.size + it) },
  ) {
    override fun openTab(tabCount: Int) = tabCount / 2

    override fun browsed(tab: SavedTab, source: SeedSource) = tab.copy(
      mosaic = source.kept.take(MOSAIC_THUMBS).map { QueueThumb(it.post.md5, DemoCatalogue.RATING) },
      posts = source.kept.size * BROWSED_PER_KEPT,
    )

    override fun cacheHome(scratch: File, files: File) = files

    override fun writeHistory(history: HeavyUseFiles) = history.write()
  }, ;

  internal fun sourcesOf(kept: List<KeptPost>): List<SeedSource> = buildList {
    var left = kept
    while (left.isNotEmpty()) {
      val posts = left.take(postsPerSource[size % postsPerSource.size])
      add(SeedSource(searches[size % searches.size], posts))
      left = left.drop(posts.size)
    }
  }

  internal abstract fun openTab(tabCount: Int): Int

  internal abstract fun browsed(tab: SavedTab, source: SeedSource): SavedTab

  internal abstract fun cacheHome(scratch: File, files: File): File

  internal abstract fun writeHistory(history: HeavyUseFiles)
}

private const val BROWSED_PER_KEPT = 8
private const val MOSAIC_THUMBS = 4
private const val FADED_SOURCES = 100
private const val GROUPS_OF_TEN_FINDS = 190
private const val FINDS_ON_ONE_SEARCH = 1_000
private const val FINDS_IN_A_CHAIN = 100
private const val TYPED_SEARCH = 0
private const val POPULAR_ORDER = "order:popularity"
private val postsPerFreshSource = listOf(250)
private val postsPerHeavySource = listOf(400, 12, 60, 150, 25, 3, 90, 8)

private val tenFindDepths = listOf(1, 1, 2, 1, 2, 3, 2, 1, 2, 1)
private val heavyFindDepths: List<Int> = buildList {
  repeat(GROUPS_OF_TEN_FINDS) {
    add(TYPED_SEARCH)
    addAll(tenFindDepths)
  }
  add(TYPED_SEARCH)
  repeat(FINDS_ON_ONE_SEARCH) { add(1) }
  add(TYPED_SEARCH)
  addAll(1..FINDS_IN_A_CHAIN)
}

private val tagNames = DemoCatalogue.tags.map { it.searchName }

private fun popularTagPairs(): List<List<String>> = tagNames.indices.flatMap { shift ->
  tagNames.mapIndexed { first, name ->
    listOf(name, tagNames[(first + shift) % tagNames.size], POPULAR_ORDER).distinct()
  }
}

private fun learntSearch(index: Int): List<String> =
  listOf(learntTagName(index), tagNames[index % tagNames.size], POPULAR_ORDER)

private fun searchesInQueueOrder(findDepths: List<Int>): List<SeedSearch> {
  val openers = mutableListOf<List<String>>()
  return findDepths.mapIndexed { index, depth ->
    openers.subList(depth, openers.size).clear()
    val search = SeedSearch(learntSearch(index), foundOn = openers.lastOrNull())
    openers += search.tags
    search
  }
}
