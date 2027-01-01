package dev.marzahn.sankaku.queue

import dev.marzahn.sankaku.Harness
import dev.marzahn.sankaku.NOW
import dev.marzahn.sankaku.auth.InMemoryTokenStore
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.TextFile
import dev.marzahn.sankaku.storedTokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class SeenStoreTest {
  private class MovableClock(var now: Instant = Instant.parse("2026-11-01T12:00:00Z")) : Clock {
    override fun now() = now
  }

  private val clock = MovableClock()
  private val file = InMemoryTextFile()

  private fun store(limit: Int = SeenStore.LIMIT) = SeenStore(file, clock, limit = limit)

  @Test
  fun theRevisionGoesUpWhenAPostIsRecordedOrTheStoreIsCleared() {
    val seen = store()
    val start = seen.revision.value

    seen.record("p1", "aa11")
    assertEquals(start + 1, seen.revision.value)

    seen.clear()
    assertEquals(start + 2, seen.revision.value)
  }

  @Test
  fun pruningRunsAtMostOnceADay() {
    store().record("old", null)

    clock.now += 90.days - 1.hours
    assertTrue(store().isSeen("old"))

    clock.now += 2.hours
    assertTrue(store().isSeen("old"))

    clock.now += 1.days
    assertFalse(store().isSeen("old"))
  }

  @Test
  fun clearingEmptiesTheStoreAndItsFile() {
    val seen = store()
    seen.record("p1", "aa11")

    seen.clear()

    assertEquals(0, seen.size)
    assertFalse(seen.isSeen("p1", "aa11"))
    assertEquals(0, store().size)
  }

  @Test
  fun signingOutClearsTheStore() = runTest {
    val h = Harness(InMemoryTokenStore(storedTokens())) { error("no requests") }
    h.session.restore()
    val seen = store()
    seen.clearOnSignOut(h.session, backgroundScope)
    runCurrent()
    seen.record("p1", "aa11")

    h.session.signOut()
    runCurrent()

    assertEquals(0, seen.size)
    assertEquals(0, store().size)
  }

  @Test
  fun aSessionThatRanOutWhileClosedClearsTheStoreAtLaunch() = runTest {
    val h = Harness(InMemoryTokenStore(storedTokens().copy(refreshExpiresAt = NOW - 1.days))) { error("no requests") }
    h.session.restore()
    store().record("p1", "aa11")
    val seen = store()

    seen.clearOnSignOut(h.session, backgroundScope)
    runCurrent()

    assertEquals(0, seen.size)
  }

  @Test
  fun aRecordAndAClearFromTwoThreadsNeverBringTheOldPostsBack() = runBlocking {
    val seen = store()
    repeat(200) { seen.record("old$it", null) }

    val recording = launch(Dispatchers.Default) { repeat(200) { seen.record("new$it", null) } }
    seen.clear()
    recording.join()

    assertTrue(seen.posts.none { it.id.startsWith("old") })
  }

  @Test
  fun atLimitRecording100PostsMatchesExpectedLookupsEvictionOrderAndRevision() = runTest {
    val base = clock.now - SeenStore.LIMIT.seconds
    val text = (0 until SeenStore.LIMIT).joinToString(
      ",",
      """{"version":1,"pruned":${clock.now.epochSeconds},"posts":[""",
      "]}",
    ) {
      """{"i":"p$it","m":"${it.toString().padStart(32, '0')}","t":${base.epochSeconds + it}}"""
    }
    val seen = SeenStore(InMemoryTextFile(text), clock, backgroundScope)
    seen.known.first { it }
    seen.revision.first { it > 0 }
    val startRevision = seen.revision.value
    var expectedRevision = startRevision
    val recordedOrder = mutableListOf<String>()
    val recordedAt = mutableMapOf<String, Instant>()

    fun recordAndCheck(id: String, md5: String?) {
      clock.now += 1.seconds
      val at = clock.now
      seen.record(id, md5)
      expectedRevision += 1
      assertEquals(expectedRevision, seen.revision.value)
      recordedOrder += id
      recordedAt[id] = at
    }

    for (i in 0 until 10) {
      val newMd5 = if (i < 5) null else "a${i.toString().padStart(31, '0')}"
      recordAndCheck("p$i", newMd5)
    }
    for (i in 25_000 until 25_020) {
      recordAndCheck("p$i", null)
    }
    for (i in 10 until 40) {
      val sharedMd5 = i.toString().padStart(32, '0').uppercase()
      recordAndCheck("dup-$i", sharedMd5)
    }
    for (i in 0 until 40) {
      val md5 = if (i % 4 == 0) null else "f${i.toString().padStart(31, '0')}"
      recordAndCheck("new-$i", md5)
    }

    assertEquals(100, recordedOrder.size)
    assertEquals(startRevision + 100, seen.revision.value)
    assertEquals(SeenStore.LIMIT, seen.size)

    val allPosts = seen.posts
    assertEquals("p80", allPosts.first().id)
    assertEquals(recordedOrder, allPosts.takeLast(100).map { it.id })

    for (i in 0 until 5) {
      val at = recordedAt.getValue("p$i")
      val keptMd5 = i.toString().padStart(32, '0')
      assertTrue(seen.isSeen("p$i"))
      assertEquals(at, seen.lastSeen("p$i"))
      assertEquals(at, seen.lastSeen("unknown", keptMd5))
      assertTrue(seen.seenSince("unknown", keptMd5, at - 1.seconds))
      assertFalse(seen.seenSince("unknown", keptMd5, at))
    }
    for (i in 5 until 10) {
      val at = recordedAt.getValue("p$i")
      val oldMd5 = i.toString().padStart(32, '0')
      val newMd5 = "a${i.toString().padStart(31, '0')}"
      assertFalse(seen.isSeen("unknown", oldMd5))
      assertEquals(at, seen.lastSeen("unknown", newMd5))
      assertTrue(seen.seenSince("p$i", null, at - 1.seconds))
    }
    for (i in 10 until 40) {
      val dupAt = recordedAt.getValue("dup-$i")
      val sharedMd5 = i.toString().padStart(32, '0')
      assertFalse(seen.isSeen("p$i"))
      assertNull(seen.lastSeen("p$i"))
      assertTrue(seen.isSeen("p$i", sharedMd5))
      assertEquals(dupAt, seen.lastSeen("p$i", sharedMd5))
      assertTrue(seen.seenSince("unknown", sharedMd5, dupAt - 1.seconds))
      assertFalse(seen.seenSince("unknown", sharedMd5, dupAt))
    }
    for (i in 40 until 80) {
      val evictedMd5 = i.toString().padStart(32, '0')
      assertFalse(seen.isSeen("p$i"))
      assertFalse(seen.isSeen("p$i", evictedMd5))
      assertNull(seen.lastSeen("p$i", evictedMd5))
      assertFalse(seen.seenSince("p$i", evictedMd5, base - 1.seconds))
    }
    for (i in 0 until 40) {
      val at = recordedAt.getValue("new-$i")
      assertTrue(seen.isSeen("new-$i"))
      assertEquals(at, seen.lastSeen("new-$i"))
      assertTrue(seen.seenSince("new-$i", null, at - 1.seconds))
      assertFalse(seen.seenSince("new-$i", null, at))
      if (i % 4 != 0) {
        val md5 = "f${i.toString().padStart(31, '0')}"
        assertTrue(seen.isSeen("other", md5))
        assertEquals(at, seen.lastSeen("other", md5))
      }
    }
  }

  private class RecordingTextFile(private var text: String? = null, var failNextWrite: Boolean = false) : TextFile {
    override val name = "seen.json"

    var attempts: Int = 0
      private set

    override fun read(): String? = text

    override fun write(text: String) {
      attempts += 1
      if (failNextWrite) {
        failNextWrite = false
        error("disk full")
      }
      this.text = text
    }

    override fun delete() {
      text = null
    }
  }

  @Test
  fun backgroundSaverWritesAfterSaveDelayAndSkipsAlreadySavedMutation() = runTest {
    val t0 = clock.now.epochSeconds
    val tracked = RecordingTextFile("""{"version":1,"pruned":$t0}""")

    val seen = SeenStore(tracked, clock, backgroundScope, io = StandardTestDispatcher(testScheduler))
    runCurrent()
    assertEquals(0, tracked.attempts)

    clock.now += 10.seconds
    seen.record("p1", "AA11")
    advanceTimeBy(SeenStore.SAVE_DELAY - 1.milliseconds)
    runCurrent()
    assertEquals(0, tracked.attempts)

    advanceTimeBy(1.milliseconds)
    runCurrent()
    assertEquals(1, tracked.attempts)
    assertEquals("""{"version":1,"pruned":$t0,"posts":[{"i":"p1","m":"AA11","t":${t0 + 10}}]}""", tracked.read())

    seen.clear()
    runCurrent()
    assertEquals(2, tracked.attempts)
    assertEquals("""{"version":1,"pruned":$t0}""", tracked.read())

    advanceTimeBy(SeenStore.SAVE_DELAY)
    runCurrent()
    assertEquals(2, tracked.attempts)
  }

  @Test
  fun concurrentReadersAndWritersStayConsistent() = runBlocking {
    val scope = CoroutineScope(SupervisorJob())
    try {
      val seen = SeenStore(file, clock, scope, limit = 500)
      val writer = launch(Dispatchers.Default) {
        repeat(1_000) { i ->
          seen.record("p$i", (i % 100).toString().padStart(32, '0'))
        }
      }
      val reader = launch(Dispatchers.Default) {
        repeat(1_000) { i ->
          val at = seen.lastSeen("p$i", (i % 100).toString().padStart(32, '0'))
          if (at != null) assertEquals(clock.now, at)
          assertTrue(seen.countSeenSince(clock.now - 1.hours) in 0..500)
          assertTrue(seen.size in 0..500)
        }
      }
      writer.join()
      reader.join()
      assertEquals(500, seen.size)
      assertTrue(seen.isSeen("p999"))
      assertFalse(seen.isSeen("p0"))
    } finally {
      scope.cancel()
    }
  }

  @Test
  fun aPostSeenUnderOneMd5AndReuploadedUnderAnotherKeepsTheLatestTime() {
    val seen = store()
    val md5A = "0123456789abcdef0123456789abcdef"
    val md5B = "fedcba9876543210fedcba9876543210"
    val md5C = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"

    val t1 = clock.now
    seen.record("p1", md5A)
    assertEquals(t1, seen.lastSeen("p1", md5A))

    clock.now += 10.seconds
    val t2 = clock.now
    seen.record("p2", md5B)

    assertTrue(seen.isSeen("p1", md5B))
    assertEquals(t2, seen.lastSeen("p1", md5B))

    clock.now += 10.seconds
    val t3 = clock.now
    seen.record("p1", md5A)
    assertEquals(t3, seen.lastSeen("p1", md5B))

    clock.now += 10.seconds
    val t4 = clock.now
    seen.record("p3", md5A.uppercase())
    assertEquals(t4, seen.lastSeen("p1", md5A))
    assertEquals(t4, seen.lastSeen("unknown", md5A))

    clock.now += 10.seconds
    val t5 = clock.now
    seen.record("p3", md5C)
    assertEquals(t3, seen.lastSeen("unknown", md5A))
    assertEquals(t5, seen.lastSeen("p3", md5A))
  }

  @Test
  fun epochNanosConversionRejectsOverflowingInstantsAndRoundTripsBounds() {
    val maxValid = Instant.fromEpochSeconds(9_223_372_036L, 854_775_807)
    val minValid = Instant.fromEpochSeconds(-9_223_372_037L, 145_224_193)
    assertEquals(Long.MAX_VALUE, toEpochNanos(maxValid))
    assertEquals(maxValid, fromEpochNanos(toEpochNanos(maxValid)))
    assertEquals(Long.MIN_VALUE + 1, toEpochNanos(minValid))
    assertEquals(minValid, fromEpochNanos(toEpochNanos(minValid)))

    assertFailsWith<IllegalArgumentException> {
      toEpochNanos(Instant.fromEpochSeconds(9_223_372_036L, 854_775_808))
    }
    assertFailsWith<IllegalArgumentException> {
      toEpochNanos(Instant.fromEpochSeconds(-9_223_372_037L, 145_224_192))
    }
  }
}
