package dev.marzahn.sankaku.features.post

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.asImage
import coil3.memory.MemoryCache
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.dto.PostDto
import org.jetbrains.skia.Bitmap
import org.junit.jupiter.api.Tag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@Tag("viewer")
class SavedPictureTest {
  private val loader = ImageLoader.Builder(PlatformContext.INSTANCE)
    .memoryCache { MemoryCache.Builder().maxSizeBytes(1024 * 1024).build() }
    .build()

  private fun route(md5: String?) = Route.Post("kept", md5, originTags = emptyList(), rating = "q")

  @Test
  fun aKeptPostsSavedPreviewStandsInUnderItsOwnIdAndShape() {
    val preview = Bitmap().apply { allocN32Pixels(30, 40) }.asImage()
    loader.memoryCache!![MemoryCache.Key("saved-Preview")] = MemoryCache.Value(preview)

    assertEquals(
      PostDto("kept", "saved", rating = "q", status = "", previewWidth = 30, previewHeight = 40),
      savedPreview(route("saved"), loader)?.post,
    )
  }

  @Test
  fun nothingStandsInWithoutASavedPreview() {
    assertNull(savedPreview(route("unsaved"), loader))
    assertNull(savedPreview(route(md5 = null), loader))
  }
}
