package dev.marzahn.sankaku.images

import coil3.PlatformContext
import dev.marzahn.sankaku.data.Variant
import dev.marzahn.sankaku.tabs.QueueThumb
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LinkedOrCachedImageRequestTest {
  private fun mayUseTheNetwork(image: PostImage) =
    linkedOrCachedImageRequest(PlatformContext.INSTANCE, image).networkCachePolicy.readEnabled

  @Test
  fun aRestoredQueueThumbnailComesFromTheCacheOnlyUntilItsPageHasLoaded() {
    val restored = QueueThumb("md5", "s").image
    val loaded = PostImage("1", "md5", Variant.Preview, url = "https://v.example.test/preview.avif")

    assertFalse(mayUseTheNetwork(restored))
    assertTrue(mayUseTheNetwork(loaded))
  }
}
