package dev.marzahn.sankaku.data

import dev.marzahn.sankaku.FixedClock
import dev.marzahn.sankaku.Harness
import dev.marzahn.sankaku.api.BooksApi
import dev.marzahn.sankaku.api.Feed
import dev.marzahn.sankaku.api.dto.BookDto
import dev.marzahn.sankaku.json
import dev.marzahn.sankaku.queue.FeedMarksStore
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.queue.TodayStore
import dev.marzahn.sankaku.update.UpdateCheck
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DamagedFilesTest {
  private val h = Harness { json("{}") }

  private fun stores(scope: CoroutineScope): Map<String, (TextFile) -> Any?> = mapOf(
    "accessibility.json" to { file ->
      AccessibilitySettings(file).let { listOf(it.showQueueButtons.value, it.leftHanded.value) }
    },
    "cache.json" to { file -> CacheSettings(file).let { listOf(it.imageBytes.value, it.videoBytes.value) } },
    "first-launch.json" to { file -> FirstLaunch(file).accepted.value },
    "grid.json" to { file -> GridSettings(file).cellWidth.value },
    "privacy.json" to { file ->
      PrivacySettings(file).let { listOf(it.hideInRecents.value, it.gOnly.value, it.startOn.value) }
    },
    "queue.json" to { file -> QueueSettings(file).let { listOf(it.forYouInQueue.value, it.switcherList.value) } },
    "outbox.json" to { file -> Outbox(file, broken = InMemoryTextFile()) { ID }.changes.value },
    "readings.json" to { file ->
      ReadingProgress(BooksApi(h.mainClient), h.session, h.connectivity, file, scope, broken = InMemoryTextFile())
        .savedOf(BookDto(id = "b1"))
    },
    "feed-marks.json" to { file -> FeedMarksStore(file, FixedClock).get(Feed.Following) },
    "seen.json" to { file -> SeenStore(file, FixedClock).posts },
    "today.json" to { file -> TodayStore(file, FixedClock).counts() },
    "updates.json" to { file -> UpdateCheck(file, h.mainClient, FixedClock).enabled.value },
    "tags.json" to { file -> TagsRepository(h.tags, file).known.value },
  )

  @Test
  fun aDamagedFileStartsWithTheDefaultsAndLeavesOneEntryWithoutItsText() = runTest {
    val quotedByTheException = assertFailsWith<SerializationException> { Json.parseToJsonElement(DAMAGED) }
    assertTrue(ID in quotedByTheException.message.orEmpty())

    stores(backgroundScope).forEach { (name, read) ->
      val defaults = read(InMemoryTextFile(name = name))
      val log = platformLogOf { assertEquals(defaults, read(InMemoryTextFile(DAMAGED, name)), name) }

      assertEquals(listOf("Damaged saved file: $name"), log.lines().filter { it.startsWith("Damaged") })
      assertTrue(log.lines()[1].endsWith(".JsonDecodingException"), log)
      assertFalse(ID in log, log)
    }
  }

  @Test
  fun aMissingFileAndAReadableOneLeaveNoEntry() = runTest {
    stores(backgroundScope).forEach { (name, read) ->
      val readable = if (name == "tags.json") "[]" else READABLE
      assertEquals("", platformLogOf { read(InMemoryTextFile(name = name)) })
      assertEquals("", platformLogOf { read(InMemoryTextFile(readable, name)) })
    }
  }

  private fun platformLogOf(block: () -> Any?): String {
    val original = System.err
    val captured = ByteArrayOutputStream()
    System.setErr(PrintStream(captured, true))
    try {
      val _ = block()
    } finally {
      System.setErr(original)
    }
    return captured.toString()
  }

  private companion object {
    const val ID = "81234567"
    const val READABLE = """{"version":1,"day":"2026-10-29","changes":[],"owner":"$ID"}"""
    const val DAMAGED = """{"version":1,"day":"2026-10-29","changes":[],"owner":"$ID""""
  }
}
