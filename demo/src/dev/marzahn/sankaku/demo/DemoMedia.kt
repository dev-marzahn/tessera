package dev.marzahn.sankaku.demo

import okio.FileSystem
import okio.Path
import okio.Path.Companion.toOkioPath

internal class MissingDemoMedia(name: String) :
  IllegalStateException("The demo media file $name is missing; run demo/generate-media.sh")

internal class DemoMedia(
  private val videos: Path,
  private val seedMedia: SeedMedia = SeedMedia.Bundled,
) {
  private fun externalFile(name: String): Path? = when (seedMedia) {
    SeedMedia.Bundled -> null
    is SeedMedia.External -> (seedMedia.dir.toOkioPath() / name).takeIf(FileSystem.SYSTEM::exists)
  }

  fun find(name: String): ByteArray? =
    externalFile(name)?.let { FileSystem.SYSTEM.read(it) { readByteArray() } }
      ?: DemoMedia::class.java.getResourceAsStream("/demo/$name")?.use { it.readBytes() }

  @Synchronized
  fun playable(post: DemoPost): String {
    externalFile(post.fileName)?.let { return it.toFile().toURI().toString() }
    val file = videos / post.fileName
    if (!FileSystem.SYSTEM.exists(file)) {
      val bytes = find(post.fileName) ?: throw MissingDemoMedia(post.fileName)
      FileSystem.SYSTEM.createDirectories(videos)
      FileSystem.SYSTEM.write(file) { write(bytes) }
    }
    return file.toFile().toURI().toString()
  }
}
