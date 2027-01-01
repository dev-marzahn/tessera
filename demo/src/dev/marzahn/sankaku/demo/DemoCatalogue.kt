package dev.marzahn.sankaku.demo

import dev.marzahn.sankaku.api.dto.TagDto
import dev.marzahn.sankaku.api.dto.TagType
import java.security.MessageDigest
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

internal fun fakeMd5Of(id: String): String =
  MessageDigest.getInstance("MD5").digest(id.encodeToByteArray()).toHexString()

internal data class DemoPost(
  val media: String,
  val fileType: String,
  val extension: String,
  val width: Int,
  val height: Int,
  val tags: List<TagDto>,
  val postedAt: Instant,
  val videoSeconds: Double?,
  val id: String = "demo-$media",
  val seedIndex: Int? = null,
) {
  val md5: String get() = fakeMd5Of(id)

  val isVideo: Boolean get() = fileType.startsWith("video/")

  val fileName: String get() = "$media.$extension"

  val previewName: String get() = "$media-preview.jpg"

  val tagNames: List<String> get() = tags.map { it.searchName }
}

internal object DemoCatalogue {
  const val RATING = "s"

  private val NEWEST = Instant.parse("2026-01-12T12:00:00Z")

  private class Spec(
    val media: String,
    val fileType: String,
    val extension: String,
    val width: Int,
    val height: Int,
    val tags: List<String>,
    val videoSeconds: Double? = null,
  )

  private val TYPES = mapOf(
    "tessera_demo" to TagType.Copyright,
    "test_pattern" to TagType.Artist,
    "portrait" to TagType.Medium,
    "landscape" to TagType.Medium,
    "still_image" to TagType.Medium,
    "video" to TagType.Medium,
    "animated" to TagType.Medium,
    "filler" to TagType.General,
  )

  private val MANY_TAGS = listOf(
    "sky", "cloud", "sun", "moon", "star", "tree", "leaf", "flower", "river", "lake", "mountain", "hill", "road",
    "bridge", "house", "window", "door", "lamp", "chair", "table", "book", "cup", "clock", "bicycle", "train", "boat",
    "kite", "balloon",
    "umbrella", "hat", "scarf", "glove", "shoe", "bag", "map", "key", "letter", "bell", "candle", "ladder",
  )

  private val SPECS = listOf(
    Spec("portrait-image", "image/jpeg", "jpg", 720, 1280, listOf("portrait", "still_image")),
    Spec("landscape-image", "image/jpeg", "jpg", 1280, 720, listOf("landscape", "still_image")),
    Spec("animated-gif", "image/gif", "gif", 360, 360, listOf("animated")),
    Spec("portrait-video", "video/mp4", "mp4", 360, 640, listOf("portrait", "video"), videoSeconds = 6.0),
    Spec("landscape-video", "video/mp4", "mp4", 640, 360, listOf("landscape", "video"), videoSeconds = 6.0),
    Spec("many-tags", "image/jpeg", "jpg", 900, 900, listOf("still_image") + MANY_TAGS),
    Spec("filler-1", "image/jpeg", "jpg", 600, 800, listOf("filler", "portrait")),
    Spec("filler-2", "image/jpeg", "jpg", 800, 600, listOf("filler", "landscape")),
    Spec("filler-3", "image/jpeg", "jpg", 700, 700, listOf("filler")),
    Spec("filler-4", "image/jpeg", "jpg", 600, 800, listOf("filler", "portrait")),
    Spec("filler-5", "image/jpeg", "jpg", 800, 600, listOf("filler", "landscape")),
    Spec("filler-6", "image/jpeg", "jpg", 700, 700, listOf("filler")),
  )

  private fun Spec.tagNames() = listOf(media.replace('-', '_'), "tessera_demo", "test_pattern") + tags

  private fun buildTags(specs: List<Spec>): List<TagDto> {
    val counts = specs.flatMap { it.tagNames() }.groupingBy { it }.eachCount()
    return counts.map { (name, count) ->
      val type = TYPES[name] ?: if (name in MANY_TAGS) TagType.General else TagType.Character
      TagDto(
        name = name.replace('_', ' '),
        type = type.id,
        tagName = name,
        id = "demo-tag-$name",
        postCount = count,
      )
    }
  }

  val tags: List<TagDto> = buildTags(SPECS)

  val posts: List<DemoPost> = buildPosts(SPECS, tags)

  private fun buildPosts(specs: List<Spec>, specTags: List<TagDto>): List<DemoPost> = specs.mapIndexed { age, spec ->
    DemoPost(
      media = spec.media,
      fileType = spec.fileType,
      extension = spec.extension,
      width = spec.width,
      height = spec.height,
      tags = spec.tagNames().map { name -> specTags.first { it.searchName == name } },
      postedAt = NEWEST - age.days,
      videoSeconds = spec.videoSeconds,
    )
  }

  private fun realVideo(media: String, ext: String, width: Int, height: Int, seconds: Double): Spec {
    val orientation = if (height > width) "portrait" else "landscape"
    return Spec(media, "video/$ext", ext, width, height, listOf(orientation, "video"), videoSeconds = seconds)
  }

  private val REAL_SPECS = listOf(
    Spec("real-image-12mp-portrait", "image/jpeg", "jpg", 3000, 4000, listOf("portrait", "still_image")),
    Spec("real-image-12mp-landscape", "image/jpeg", "jpg", 4000, 3000, listOf("landscape", "still_image")),
    Spec("real-image-16mp-portrait", "image/png", "png", 3200, 5000, listOf("portrait", "still_image")),
    Spec("real-image-8mp-landscape", "image/jpeg", "jpg", 3840, 2160, listOf("landscape", "still_image") + MANY_TAGS),
    Spec("real-animated", "image/gif", "gif", 600, 600, listOf("animated")),
    realVideo("real-video-1080p-30s", "mp4", 1920, 1080, 30.0),
    realVideo("real-video-1080p-60s", "webm", 1080, 1920, 60.0),
    realVideo("real-video-4k-45s", "mp4", 3840, 2160, 45.0),
    realVideo("real-video-1080p-120s", "mp4", 1920, 1080, 120.0),
    realVideo("real-video-4k-30s", "mp4", 2160, 3840, 30.0),
  )

  val realPosts: List<DemoPost> = buildPosts(REAL_SPECS, buildTags(REAL_SPECS))

  val realMediaFileNames: List<String> = realPosts.flatMap { listOf(it.fileName, it.previewName) }
}
