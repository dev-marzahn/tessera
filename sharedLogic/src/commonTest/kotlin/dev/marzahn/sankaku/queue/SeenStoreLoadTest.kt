package dev.marzahn.sankaku.queue

import dev.marzahn.sankaku.data.HashedPost
import dev.marzahn.sankaku.data.PreviewHash
import dev.marzahn.sankaku.data.TextFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class SeenStoreLoadTest {
  private val now = Instant.parse("2026-11-01T12:00:00Z")
  private val clock = object : Clock {
    override fun now() = now
  }

  private class SlowFile(private var text: String?, var whileReading: () -> Unit = {}) : TextFile {
    override val name = "seen.json"

    var writes = 0
      private set

    override fun read(): String? = text.also { whileReading() }

    override fun write(text: String) {
      writes++
      this.text = text
    }

    override fun delete() {
      text = null
    }
  }

  private fun entry(id: String, at: Instant) = """{"i":"$id","t":${at.epochSeconds}}"""

  private fun fileWith(vararg entries: String, pruned: Instant = now, pictures: String = "") = SlowFile(
    """{"version":1,"pruned":${pruned.epochSeconds},"posts":[${entries.joinToString(",")}],"pictures":[$pictures]}""",
  )

  private fun TestScope.storeOver(file: TextFile, scope: CoroutineScope = backgroundScope) =
    SeenStore(file, clock, scope, io = StandardTestDispatcher(testScheduler))

  private fun TestScope.saveIsDue() {
    advanceTimeBy(SeenStore.SAVE_DELAY)
    runCurrent()
  }

  private fun picture(id: String, hash: String) = HashedPost(id, PreviewHash.decode(hash)!!, null, null)

  @Test
  fun whatIsSeenDuringASlowReadIsKeptWithTheStoredHistory() = runTest {
    val storedHash = "0123456789abcdef".repeat(4)
    val file = fileWith(
      entry("stored", now - 2.days),
      entry("seen-again", now - 1.days),
      entry("stored-newer", now + 1.hours),
      pictures = """{"i":"stored","h":"$storedHash"}""",
    )
    val seen = storeOver(file)
    val fresh = picture("fresh", "f".repeat(64))
    var revisionWhileReading = 0
    file.whileReading = {
      seen.record("seen-again", null)
      seen.record("stored-newer", null)
      seen.record("fresh", null)
      seen.recordPicture(fresh)
      revisionWhileReading = seen.revision.value
      assertFalse(seen.known.value)
    }

    runCurrent()

    fun assertMerged(store: SeenStore) {
      assertEquals(now - 2.days, store.lastSeen("stored"))
      assertEquals(now, store.lastSeen("seen-again"))
      assertEquals(now + 1.hours, store.lastSeen("stored-newer"))
      assertEquals(now, store.lastSeen("fresh"))
      assertEquals(picture("stored", storedHash), store.picture("stored"))
      assertEquals(fresh, store.picture("fresh"))
    }
    assertTrue(seen.known.value)
    assertTrue(seen.revision.value > revisionWhileReading)
    assertMerged(seen)
    assertEquals(0, file.writes)
    saveIsDue()
    assertEquals(1, file.writes)
    file.whileReading = {}
    assertMerged(SeenStore(file, clock))
  }

  @Test
  fun closingTheAppDuringTheReadLeavesTheFileAsItWas() = runTest {
    val file = fileWith(entry("stored", now - 1.days), pruned = now - 2.days)
    val app = CoroutineScope(Job())
    val seen = storeOver(file, app)
    file.whileReading = {
      seen.record("fresh", null)
      val closing = launch(UnconfinedTestDispatcher(testScheduler)) { seen.saving.saveNow() }
      assertTrue(closing.isCompleted)
      app.cancel()
    }

    runCurrent()
    saveIsDue()

    assertEquals(0, file.writes)
  }

  @Test
  fun clearingDuringTheReadDropsTheStoredHistoryInMemoryAndOnDisk() = runTest {
    val file = fileWith(entry("stored", now - 1.days), pictures = """{"i":"stored","h":"${"0".repeat(64)}"}""")
    val seen = storeOver(file)
    file.whileReading = {
      seen.record("before", null)
      seen.clear()
      seen.record("after", null)
      assertEquals(0, file.writes)
    }

    runCurrent()

    assertEquals(listOf("after"), seen.posts.map { it.id })
    assertNull(seen.picture("stored"))
    file.whileReading = {}
    assertEquals(listOf("after"), SeenStore(file, clock).posts.map { it.id })
  }

  @Test
  fun theDaysCleanupReachesTheFileWithTheBackgroundSave() = runTest {
    val file = fileWith(entry("old", now - 91.days), entry("recent", now - 1.days), pruned = now - 1.days)
    val seen = storeOver(file)

    runCurrent()
    assertEquals(listOf("recent"), seen.posts.map { it.id })
    assertEquals(0, file.writes)

    saveIsDue()
    assertEquals(
      """{"version":1,"pruned":${now.epochSeconds},"posts":[${entry("recent", now - 1.days)}]}""",
      file.read(),
    )
  }

  @Test
  fun aFileThatCantBeReadStartsAnEmptyHistory() = runTest {
    val missing = SlowFile(null)
    val garbled = SlowFile("not json")
    val failing = SlowFile(null, whileReading = { error("unreadable") })
    val outOfRange = SlowFile("""{"version":1,"posts":[{"i":"p1","t":${Long.MAX_VALUE}}]}""")

    listOf(missing, garbled, failing, outOfRange).forEach { file ->
      val seen = storeOver(file)
      runCurrent()
      assertTrue(seen.known.value)
      assertEquals(0, seen.size)
    }
  }
}
