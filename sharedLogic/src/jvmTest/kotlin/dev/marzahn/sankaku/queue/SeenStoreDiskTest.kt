package dev.marzahn.sankaku.queue

import dev.marzahn.sankaku.data.DiskTextFile
import dev.marzahn.sankaku.data.HashedPost
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PreviewHash
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class SeenStoreDiskTest {
  @Test
  fun saving50000SeenPostsMatchesOldEncodeToStringByteForByte() {
    val dir = Files.createTempDirectory("seen-store-disk-test").toFile()
    try {
      var now = Instant.parse("2026-11-01T12:00:00Z")
      val clock = object : Clock {
        override fun now() = now
      }
      val base = now - SeenStore.LIMIT.seconds
      val initial = (0 until SeenStore.LIMIT).joinToString(
        ",",
        """{"version":1,"pruned":${now.epochSeconds},"posts":[""",
        "]}",
      ) { i ->
        val md5Part = if (i % 5 == 0) "" else ""","m":"${i.toString().padStart(32, '0')}""""
        """{"i":"p$i"$md5Part,"t":${base.epochSeconds + i}}"""
      }

      val target = File(dir, "seen.json")
      val diskFile = DiskTextFile(target)
      diskFile.write(initial)
      val memoryFile = InMemoryTextFile(initial)

      val diskStore = SeenStore(diskFile, clock)
      val memoryStore = SeenStore(memoryFile, clock)

      now += 5.seconds
      val picture = HashedPost("p1", PreviewHash.decode("0123456789abcdef".repeat(4))!!, parentId = "p0", created = now)
      diskStore.recordPicture(picture)
      memoryStore.recordPicture(picture)

      now += 5.seconds
      diskStore.record("p-unicode-αβγ", "a".repeat(32))
      memoryStore.record("p-unicode-αβγ", "a".repeat(32))

      val expectedBytes = memoryFile.read()!!.toByteArray(Charsets.UTF_8)
      val actualBytes = target.readBytes()

      assertEquals(SeenStore.LIMIT, diskStore.size)
      assertContentEquals(expectedBytes, actualBytes)
    } finally {
      dir.deleteRecursively()
    }
  }
}
