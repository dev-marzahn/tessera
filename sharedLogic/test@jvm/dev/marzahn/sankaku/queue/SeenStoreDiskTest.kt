package dev.marzahn.sankaku.queue

import dev.marzahn.conventions.testing.TimeLimit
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

@TimeLimit(seconds = 40)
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

  @Test
  fun saving50000SeenPostsMatchesLiteralOldFormatByteForByte() {
    val dir = Files.createTempDirectory("seen-store-literal-test").toFile()
    try {
      var now = Instant.parse("2026-11-01T12:00:00Z")
      val clock = object : Clock {
        override fun now() = now
      }
      val base = now - SeenStore.LIMIT.seconds
      val hexHash = "0123456789abcdef".repeat(4)

      fun entryJson(index: Int): String {
        val md5 = when {
          index % 5 == 0 -> null
          index == 1 -> "ABCDEF0123456789ABCDEF0123456789"
          index == 2 -> "non-hex-md5-value"
          else -> index.toString().padStart(32, '0')
        }
        val md5Part = if (md5 == null) "" else ""","m":"$md5""""
        return """{"i":"p$index"$md5Part,"t":${base.epochSeconds + index}}"""
      }

      val initial = (0 until SeenStore.LIMIT).joinToString(
        ",",
        """{"version":1,"pruned":${now.epochSeconds},"posts":[""",
        "]}",
        transform = ::entryJson,
      )

      val target = File(dir, "seen.json")
      val diskFile = DiskTextFile(target)
      diskFile.write(initial)

      val store = SeenStore(diskFile, clock)

      now += 5.seconds
      val pictureTime = now
      val picture = HashedPost("p1", PreviewHash.decode(hexHash)!!, parentId = "p0", created = pictureTime)
      store.recordPicture(picture)

      now += 5.seconds
      val unicodeTime = Instant.fromEpochSeconds(now.epochSeconds, 987_654_321)
      now = unicodeTime
      store.record("p-unicode-αβγ", "a".repeat(32))

      val expectedPosts = buildString {
        for (i in 1 until SeenStore.LIMIT) {
          append(entryJson(i))
          append(',')
        }
        append("""{"i":"p-unicode-αβγ","m":"${"a".repeat(32)}","t":${unicodeTime.epochSeconds}}""")
      }
      val expectedJson =
        """{"version":1,"pruned":${(base + SeenStore.LIMIT.seconds).epochSeconds},""" +
          """"posts":[$expectedPosts],""" +
          """"pictures":[{"i":"p1","h":"$hexHash","p":"p0","c":${pictureTime.epochSeconds}}]}"""

      assertEquals(SeenStore.LIMIT, store.size)
      assertContentEquals(expectedJson.toByteArray(Charsets.UTF_8), target.readBytes())
    } finally {
      dir.deleteRecursively()
    }
  }
}
