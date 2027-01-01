package dev.marzahn.sankaku.demo

import dev.marzahn.sankaku.data.PreviewHash
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue
import okio.FileSystem

class DemoPicturesTest {
  private val media = DemoMedia(videos = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "demo-pictures-plays-no-videos")

  private class Picture(val post: DemoPost, val name: String, val hash: PreviewHash)

  private fun pictures(post: DemoPost): List<Picture> =
    listOfNotNull(post.previewName, post.fileName.takeUnless { post.isVideo })
      .map { name -> Picture(post, name, hashOf(name)) }

  private fun hashOf(name: String): PreviewHash {
    val bytes = media.find(name) ?: throw MissingDemoMedia(name)
    val image = ImageIO.read(ByteArrayInputStream(bytes))
    val argb = image.getRGB(0, 0, image.width, image.height, null, 0, image.width)
    return PreviewHash.of(argb, image.width, image.height) ?: error("$name has too little contrast to hash")
  }

  @Test
  fun noTwoDemoPostsPicturesCountAsCopiesOfEachOther() {
    val pictures = DemoCatalogue.posts.flatMap(::pictures)
    val copies = pictures.flatMapIndexed { index, picture ->
      pictures.drop(index + 1)
        .filter { it.post != picture.post && it.hash.matches(picture.hash) }
        .map { "${picture.name} and ${it.name} (${picture.hash.distance(it.hash)} bits apart)" }
    }
    assertTrue(
      copies.isEmpty(),
      "pictures within ${PreviewHash.THRESHOLD} bits of each other:\n" + copies.joinToString("\n"),
    )
  }
}
