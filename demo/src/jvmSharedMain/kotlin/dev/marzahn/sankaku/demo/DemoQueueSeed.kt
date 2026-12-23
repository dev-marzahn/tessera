package dev.marzahn.sankaku.demo

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.DiskTextFile
import dev.marzahn.sankaku.di.SEEN_FILE_NAME
import dev.marzahn.sankaku.di.TABS_FILE_NAME
import dev.marzahn.sankaku.di.TAGS_FILE_NAME
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.queue.SessionId
import dev.marzahn.sankaku.tabs.FileTabStateStore
import dev.marzahn.sankaku.tabs.FoundOn
import dev.marzahn.sankaku.tabs.SavedFaded
import dev.marzahn.sankaku.tabs.SavedTab
import dev.marzahn.sankaku.tabs.SavedTabs
import java.io.File
import kotlin.time.Clock

internal object DemoQueueSeed {
  private const val MARKER_FILE = "demo-seed-media.txt"
  private const val VIDEO_EVERY = 4
  private const val SECONDS_BETWEEN_SEARCHES = 600L

  private val byMedia: Map<String, DemoPost> = (DemoCatalogue.posts + DemoCatalogue.realPosts).associateBy { it.media }

  fun resolve(id: String): DemoPost? {
    if (!id.startsWith(KeptPost.ID_PREFIX)) return null
    val rest = id.removePrefix(KeptPost.ID_PREFIX)
    val sep = rest.indexOf('-')
    if (sep <= 0) return null
    val index = rest.substring(0, sep).toIntOrNull() ?: return null
    val post = byMedia[rest.substring(sep + 1)] ?: return null
    return KeptPost(index, post).post
  }

  fun savedTabs(seed: QueueSeed, nowEpochSeconds: Long): SavedTabs =
    savedTabs(seed.use, keptPosts(seed), nowEpochSeconds)

  private fun savedTabs(use: SeedUse, kept: List<KeptPost>, nowEpochSeconds: Long): SavedTabs {
    val keptBlocks = use.sourcesOf(kept).flatMapIndexed { number, source ->
      val block = "seed-block-$number"
      val sourceTab = sourceTab(block, source.tags, touched = nowEpochSeconds - number * 1_000L)
      listOf(use.browsed(sourceTab, source)) +
        source.kept.map { keptTab(it, block, source.tags, nowEpochSeconds - it.index) }
    }
    val laterSources = use.laterSearches.mapIndexed { number, search ->
      val openedAt = searchTime(nowEpochSeconds, number, use.laterSearches.size)
      sourceTab("seed-later-$number", search.tags, touched = openedAt)
        .copy(foundOn = search.foundOn?.let { FoundOn(it, at = openedAt) })
    }
    val tabs = keptBlocks + laterSources
    return SavedTabs(
      activeIndex = use.openTab(tabs.size),
      tabs = tabs,
      version = SavedTabs.VERSION,
      session = SessionId.EARLIER.value,
      faded = use.fadedSearches.mapIndexed { number, tags ->
        val fadedAt = searchTime(nowEpochSeconds, number, use.fadedSearches.size)
        SavedFaded(fadedAt, listOf(sourceTab("seed-faded-$number", tags, touched = fadedAt)))
      },
    )
  }

  private fun searchTime(nowEpochSeconds: Long, number: Int, count: Int): Long =
    nowEpochSeconds - (count - number) * SECONDS_BETWEEN_SEARCHES

  private fun keptPosts(seed: QueueSeed): List<KeptPost> {
    val (videos, stills) = when (seed.media) {
      SeedMedia.Bundled -> DemoCatalogue.posts
      is SeedMedia.External -> DemoCatalogue.realPosts
    }.partition { it.isVideo }
    return List(seed.keptCount) { index ->
      val videosBefore = index / VIDEO_EVERY
      val post = if (index % VIDEO_EVERY == VIDEO_EVERY - 1) {
        videos[videosBefore % videos.size]
      } else {
        stills[(index - videosBefore) % stills.size]
      }
      KeptPost(index, post)
    }
  }

  private fun sourceTab(block: String, tags: List<String>, touched: Long) = SavedTab(
    id = block,
    routes = listOf(Route.Grid(tags = tags)),
    block = block,
    kind = QueueKind.Source,
    touched = touched,
    addedIn = SessionId.EARLIER.value,
  )

  private fun keptTab(kept: KeptPost, block: String, sourceTags: List<String>, keptAt: Long) = SavedTab(
    id = "seed-post-${kept.index}",
    routes = listOf(
      Route.Post(
        id = kept.post.id,
        md5 = kept.post.md5,
        originTags = sourceTags,
        label = kept.post.media.replace('-', ' '),
        rating = DemoCatalogue.RATING,
      ),
    ),
    block = block,
    kind = QueueKind.KeptPost,
    touched = keptAt,
    addedIn = SessionId.EARLIER.value,
    keptAt = keptAt,
  )

  fun writeIfMissing(
    dir: File,
    seed: QueueSeed,
    nowEpochSeconds: Long = Clock.System.now().epochSeconds,
  ): Boolean {
    val tabsFile = File(dir, TABS_FILE_NAME)
    val markerFile = File(dir, MARKER_FILE)
    if (tabsFile.exists() && markerFile.isFile && markerFile.readText() == seed.marker) return false
    val imageCache = imageCacheIn(dir)
    require(!seed.media.isInside(imageCache)) {
      "Seed media must not be inside ${imageCache.path}: a new seed empties it"
    }
    val seeded = listOf(markerFile, tabsFile, File(dir, SEEN_FILE_NAME), File(dir, TAGS_FILE_NAME), imageCache)
    seeded.forEach { check(it.deleteRecursively()) { "Could not delete the earlier seed's ${it.path}" } }
    dir.mkdirs()
    val kept = keptPosts(seed)
    FileTabStateStore(DiskTextFile(tabsFile)).save(savedTabs(seed.use, kept, nowEpochSeconds))
    seed.use.writeHistory(HeavyUseFiles(dir, kept.map { it.post }, seed.media, nowEpochSeconds))
    markerFile.writeText(seed.marker)
    return true
  }
}
