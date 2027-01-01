package dev.marzahn.sankaku.di

import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.Outbox
import dev.marzahn.sankaku.data.ReadingProgress
import dev.marzahn.sankaku.data.TextFile
import dev.marzahn.sankaku.data.TextFiles
import dev.marzahn.sankaku.features.post.PlayerPreferences
import dev.marzahn.sankaku.tabs.FileTabStateStore
import dev.marzahn.sankaku.tabs.migrateReopenHint
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.testing.testTokens
import dev.marzahn.sankaku.ui.Tip
import dev.marzahn.sankaku.ui.Tips
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DamagedFilesTest {
  private val files = ConcurrentHashMap<String, TextFile>()

  private val app = TestKoin(
    tokens = testTokens(),
    overrides = {
      single { TextFiles { name -> files.computeIfAbsent(name) { InMemoryTextFile(name = name) } } }
    },
  )

  @AfterTest
  fun stopTheApp() = app.stop()

  private val stores: Map<String, (TextFile) -> Any?> = mapOf(
    "player.json" to { file -> PlayerPreferences(file).let { listOf(it.volume, it.muted, it.startMuted) } },
    "tabs.json" to { file -> FileTabStateStore(file).load() },
    "tips.json" to { file -> Tip.entries.filter(Tips(file, touch = true)::pending) },
    "reopen-hint.json" to { file ->
      Tips(InMemoryTextFile(), touch = true).also { migrateReopenHint(file, it) }.pending(Tip.ReopenHold)
    },
  )

  @Test
  fun aDamagedFileStartsWithTheDefaultsAndLeavesOneEntryWithoutItsText() {
    stores.forEach { (name, read) ->
      val defaults = read(InMemoryTextFile(name = name))
      val log = platformLogOf { assertEquals(defaults, read(InMemoryTextFile(DAMAGED, name)), name) }

      assertEquals(listOf("Damaged saved file: $name"), log.lines().filter { it.startsWith("Damaged") })
      assertTrue(log.lines()[1].endsWith(".JsonDecodingException"), log)
      assertFalse(ID in log, log)
    }
  }

  @Test
  fun aMissingFileAndAReadableOneLeaveNoEntry() {
    stores.forEach { (name, read) ->
      assertEquals("", platformLogOf { read(InMemoryTextFile(name = name)) })
      assertEquals("", platformLogOf { read(InMemoryTextFile(READABLE, name)) })
    }
  }

  @Test
  fun theAppKeepsDamagedUnsentChangesAndReadingsEachInItsOwnFile() {
    files["outbox.json"] = InMemoryTextFile("a damaged outbox")
    files["readings.json"] = InMemoryTextFile("damaged readings")
    app.start()

    app.get<Outbox>()
    app.get<ReadingProgress>()

    assertEquals("a damaged outbox", files["outbox.json.broken"]?.read())
    assertEquals("damaged readings", files["readings.json.broken"]?.read())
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
    const val READABLE = """{"version":2,"activeIndex":0,"tabs":[],"session":"$ID"}"""
    const val DAMAGED = """{"version":2,"activeIndex":0,"tabs":[],"session":"$ID""""
  }
}
