package dev.marzahn.sankaku.demo

import coil3.disk.DiskCache
import dev.marzahn.sankaku.api.dto.TagSuggestion
import dev.marzahn.sankaku.api.dto.TagType
import dev.marzahn.sankaku.data.CacheSizes
import dev.marzahn.sankaku.data.Variant
import dev.marzahn.sankaku.di.SEEN_FILE_NAME
import dev.marzahn.sankaku.di.TAGS_FILE_NAME
import dev.marzahn.sankaku.images.PostImage
import dev.marzahn.sankaku.queue.SeenStore
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okio.Path.Companion.toOkioPath
import java.io.File
import kotlin.time.Duration.Companion.days

internal fun learntTagName(index: Int) = "learnt_tag_$index"

internal class HeavyUseFiles(
  private val dir: File,
  private val kept: List<DemoPost>,
  private val seedMedia: SeedMedia,
  private val nowEpochSeconds: Long,
) {
  fun write() {
    File(dir, SEEN_FILE_NAME).writeText(seen())
    File(dir, TAGS_FILE_NAME).writeText(Json.encodeToString(ListSerializer(TagSuggestion.serializer()), learntTags()))
    cachePreviews(imageCacheIn(dir), DemoMedia(videos = dir.toOkioPath(), seedMedia))
  }

  private fun seen(): String = buildJsonObject {
    put("version", 1)
    put("pruned", nowEpochSeconds)
    putJsonArray("posts") {
      repeat(SeenStore.LIMIT) { index ->
        val id = seenId(index)
        addJsonObject {
          put("i", id)
          put("m", fakeMd5Of(id))
          put("t", nowEpochSeconds - SEEN_FOR.inWholeSeconds * (SeenStore.LIMIT - index) / SeenStore.LIMIT)
        }
      }
    }
    putJsonArray("pictures") {
      repeat(SeenStore.PICTURES_LIMIT) { index ->
        val id = seenId(SeenStore.LIMIT - SeenStore.PICTURES_LIMIT + index)
        addJsonObject {
          put("i", id)
          put("h", fakeMd5Of(id).repeat(2))
          put("c", nowEpochSeconds - SEEN_FOR.inWholeSeconds)
        }
      }
    }
  }.toString()

  private fun seenId(index: Int): String =
    if (index % SEEN_PER_KEPT == 0) kept.getOrNull(index / SEEN_PER_KEPT)?.id ?: browsedId(index) else browsedId(index)

  private fun browsedId(index: Int) = "demo-seen-$index"

  private fun learntTags(): List<TagSuggestion> {
    val used = DemoCatalogue.tags.map {
      TagSuggestion(tagName = it.searchName, name = it.name, type = it.type, postCount = it.postCount)
    }
    val others = List(LEARNT_TAGS - used.size) { index ->
      TagSuggestion(
        tagName = learntTagName(index),
        name = "learnt tag $index",
        type = TagType.General.id,
        postCount = index,
        rating = DemoCatalogue.RATING,
      )
    }
    return others + used
  }

  private fun cachePreviews(folder: File, media: DemoMedia) {
    val browsedPreviews = List(kept.size) { index ->
      fakeMd5Of(browsedId(index)) to DemoCatalogue.posts[index % DemoCatalogue.posts.size].previewName
    }
    val keptPreviews = kept.map { it.md5 to it.previewName }
    val pictures = mutableMapOf<String, ByteArray>()
    val cache = DiskCache.Builder().directory(folder.toOkioPath()).maxSizeBytes(CacheSizes.Images.default).build()
    for ((md5, name) in browsedPreviews + keptPreviews) {
      val picture = pictures.getOrPut(name) { media.find(name) ?: throw MissingDemoMedia(name) }
      val editor = checkNotNull(cache.openEditor(PostImage.cacheKey(md5, Variant.Preview))) {
        "Could not write to the image cache in ${folder.path}"
      }
      cache.fileSystem.write(editor.metadata) {}
      cache.fileSystem.write(editor.data) { write(picture) }
      editor.commit()
    }
    cache.shutdown()
  }

  private companion object {
    const val LEARNT_TAGS = 5_000
    const val SEEN_PER_KEPT = 8
    val SEEN_FOR = 80.days
  }
}
