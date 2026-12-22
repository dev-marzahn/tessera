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

  internal val marker: String get() = "v$CONTENT_VERSION:${media.marker}:$keptCount:$use"

  private companion object {
    const val CONTENT_VERSION = 2
  }
}

internal class KeptPost(val index: Int, original: DemoPost) {
  val post: DemoPost = original.copy(id = "$ID_PREFIX$index-${original.media}", seedIndex = index)

  companion object {
    const val ID_PREFIX = "demo-seed-"
  }
}

internal class SeedSource(val tags: List<String>, val kept: List<KeptPost>)

enum class SeedUse(private val postsPerSource: List<Int>, private val searches: List<List<String>>) {
  Fresh(postsPerFreshSource, searches = listOf(emptyList<String>()) + tagNames.map(::listOf)) {
    override fun openTab(tabCount: Int) = 1

    override fun browsed(tab: SavedTab, source: SeedSource) = tab

    override fun cacheHome(scratch: File, files: File) = scratch

    override fun writeHistory(history: HeavyUseFiles) = Unit
  },
  Heavy(postsPerHeavySource, searches = popularTagPairs()) {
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
private val postsPerFreshSource = listOf(250)
private val postsPerHeavySource = listOf(400, 12, 60, 150, 25, 3, 90, 8)

private val tagNames = DemoCatalogue.tags.map { it.searchName }

private fun popularTagPairs(): List<List<String>> = tagNames.indices.flatMap { shift ->
  tagNames.mapIndexed { first, name ->
    listOf(name, tagNames[(first + shift) % tagNames.size], "order:popularity").distinct()
  }
}
