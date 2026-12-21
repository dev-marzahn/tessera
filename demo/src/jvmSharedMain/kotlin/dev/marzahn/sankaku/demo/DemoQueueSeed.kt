package dev.marzahn.sankaku.demo

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.DiskTextFile
import dev.marzahn.sankaku.di.TABS_FILE_NAME
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.queue.SessionId
import dev.marzahn.sankaku.tabs.FileTabStateStore
import dev.marzahn.sankaku.tabs.SavedTab
import dev.marzahn.sankaku.tabs.SavedTabs
import java.io.File
import kotlin.time.Clock

internal object DemoQueueSeed {
  private const val PREFIX = "demo-seed-"
  private const val MEDIA_MARKER_FILE = "demo-seed-media.txt"
  private const val POSTS_PER_BLOCK = 250
  private const val VIDEO_EVERY = 4

  private val defaultVideos: List<DemoPost> = DemoCatalogue.posts.filter { it.isVideo }
  private val defaultNonVideos: List<DemoPost> = DemoCatalogue.posts.filterNot { it.isVideo }
  private val realVideos: List<DemoPost> = DemoCatalogue.realPosts.filter { it.isVideo }
  private val realNonVideos: List<DemoPost> = DemoCatalogue.realPosts.filterNot { it.isVideo }
  private val byMedia: Map<String, DemoPost> = (DemoCatalogue.posts + DemoCatalogue.realPosts).associateBy { it.media }
  private val blockTagPool: List<List<String>> = listOf(emptyList<String>()) +
    DemoCatalogue.tags.map { listOf(it.searchName) }

  fun postId(index: Int, media: String): String = "$PREFIX$index-$media"

  fun resolve(id: String): DemoPost? {
    if (!id.startsWith(PREFIX)) return null
    val rest = id.removePrefix(PREFIX)
    val sep = rest.indexOf('-')
    if (sep <= 0) return null
    val index = rest.substring(0, sep).toIntOrNull() ?: return null
    val post = byMedia[rest.substring(sep + 1)] ?: return null
    return post.copy(id = id, seedIndex = index)
  }

  fun savedTabs(
    keptCount: Int,
    media: SeedMedia = SeedMedia.Bundled,
    nowEpochSeconds: Long,
  ): SavedTabs {
    require(keptCount > 0) { "keptCount must be positive" }
    val (videos, nonVideos) = when (media) {
      SeedMedia.Bundled -> defaultVideos to defaultNonVideos
      is SeedMedia.External -> realVideos to realNonVideos
    }
    val tabs = ArrayList<SavedTab>(keptCount + (keptCount + POSTS_PER_BLOCK - 1) / POSTS_PER_BLOCK)
    var videoCursor = 0
    var nonVideoCursor = 0
    for (index in 0 until keptCount) {
      val blockIndex = index / POSTS_PER_BLOCK
      val blockId = "seed-block-$blockIndex"
      val blockTags = blockTagPool[blockIndex % blockTagPool.size]
      if (index % POSTS_PER_BLOCK == 0) {
        tabs += SavedTab(
          id = blockId,
          routes = listOf(Route.Grid(tags = blockTags)),
          block = blockId,
          kind = QueueKind.Source,
          touched = nowEpochSeconds - blockIndex * 1_000L,
          addedIn = SessionId.EARLIER.value,
        )
      }
      val post = if (index % VIDEO_EVERY == VIDEO_EVERY - 1) {
        videos[videoCursor++ % videos.size]
      } else {
        nonVideos[nonVideoCursor++ % nonVideos.size]
      }
      val id = postId(index, post.media)
      tabs += SavedTab(
        id = "seed-post-$index",
        routes = listOf(
          Route.Post(
            id = id,
            md5 = fakeMd5Of(id),
            originTags = blockTags,
            label = post.media.replace('-', ' '),
            rating = DemoCatalogue.RATING,
          ),
        ),
        block = blockId,
        kind = QueueKind.KeptPost,
        touched = nowEpochSeconds - index,
        addedIn = SessionId.EARLIER.value,
        keptAt = nowEpochSeconds - index,
      )
    }
    return SavedTabs(
      activeIndex = 1,
      tabs = tabs,
      version = SavedTabs.VERSION,
      session = SessionId.EARLIER.value,
    )
  }

  fun writeIfMissing(
    dir: File,
    keptCount: Int,
    media: SeedMedia = SeedMedia.Bundled,
    nowEpochSeconds: Long = Clock.System.now().epochSeconds,
  ): Boolean {
    val tabsFile = File(dir, TABS_FILE_NAME)
    val markerFile = File(dir, MEDIA_MARKER_FILE)
    val marker = "${media.marker}:$keptCount"
    if (tabsFile.exists() && markerFile.isFile && markerFile.readText() == marker) return false
    dir.mkdirs()
    FileTabStateStore(DiskTextFile(tabsFile)).save(savedTabs(keptCount, media, nowEpochSeconds))
    markerFile.writeText(marker)
    return true
  }
}
