package dev.marzahn.sankaku.queue

import dev.marzahn.sankaku.Harness
import dev.marzahn.sankaku.NOW
import dev.marzahn.sankaku.auth.InMemoryTokenStore
import dev.marzahn.sankaku.data.HashedPost
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PreviewHash
import dev.marzahn.sankaku.data.TextFile
import dev.marzahn.sankaku.storedTokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.TimeSource
import kotlin.time.measureTime

@OptIn(ExperimentalCoroutinesApi::class)
class SeenStoreTest {
  private class MovableClock(var now: Instant = Instant.parse("2026-11-01T12:00:00Z")) : Clock {
    override fun now() = now
  }

  private val clock = MovableClock()
  private val file = InMemoryTextFile()

  private fun store(limit: Int = SeenStore.LIMIT) = SeenStore(file, clock, limit = limit)

  @Test
  fun aRecordedPostIsSeenAndOthersAreNot() {
    val seen = store()

    seen.record("p1", "aa11")

    assertTrue(seen.isSeen("p1"))
    assertFalse(seen.isSeen("p2"))
    assertEquals(clock.now, seen.lastSeen("p1"))
  }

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
  fun anExactCopyCountsAsSeenByItsMd5() {
    val seen = store()

    seen.record("p1", "AA11")

    assertTrue(seen.isSeen("p9", "aa11"))
    assertFalse(seen.isSeen("p9", "bb22"))
    assertFalse(seen.isSeen("p9"))
  }

  @Test
  fun seenSinceKeptIsRightBeforeAndAfterKeptAgain() {
    val seen = store()
    val kept = clock.now
    assertFalse(seen.seenSince("p1", "aa11", kept))

    clock.now += 1.minutes
    seen.record("p1", "aa11")
    assertTrue(seen.seenSince("p1", "aa11", kept))

    clock.now += 1.minutes
    val keptAgain = clock.now
    assertFalse(seen.seenSince("p1", "aa11", keptAgain))

    clock.now += 1.minutes
    seen.record("p1", "aa11")
    assertTrue(seen.seenSince("p1", "aa11", keptAgain))
  }

  @Test
  fun aCopySeenAfterKeepingCountsForSeenSinceKept() {
    val seen = store()
    val kept = clock.now
    clock.now += 1.minutes

    seen.record("p2", "aa11")

    assertTrue(seen.seenSince("p1", "aa11", kept))
  }

  @Test
  fun itIsSavedAndReadBack() {
    store().record("p1", "aa11")
    clock.now += 1.hours

    val again = store()

    assertTrue(again.isSeen("p1"))
    assertTrue(again.isSeen("p7", "aa11"))
    assertEquals(1, again.size)
  }

  @Test
  fun postsNotSeenFor90DaysArePrunedAtLaunch() {
    val seen = store()
    seen.record("old", null)
    clock.now += 60.days
    seen.record("recent", null)

    clock.now += 31.days
    val relaunched = store()

    assertFalse(relaunched.isSeen("old"))
    assertTrue(relaunched.isSeen("recent"))
    assertEquals(1, relaunched.size)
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
  fun theStoreKeepsOnlyTheNewestPostsUpToItsBound() {
    val seen = store(limit = 3)

    listOf("p1", "p2", "p3").forEach {
      clock.now += 1.minutes
      seen.record(it, null)
    }
    clock.now += 1.minutes
    seen.record("p1", null)
    clock.now += 1.minutes
    seen.record("p4", null)

    assertEquals(listOf("p3", "p1", "p4"), seen.posts.map { it.id })
    assertNull(seen.lastSeen("p2"))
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
  fun clearingClearsTheOtherCopiesToo() {
    var cleared = 0
    val seen = SeenStore(InMemoryTextFile(), onClear = { cleared++ })
    seen.record("p1", "aa11")

    seen.clear()

    assertEquals(1, cleared)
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
  fun aLaunchWithoutASessionClearsNothing() = runTest {
    val h = Harness(InMemoryTokenStore()) { error("no requests") }
    store().record("p1", "aa11")
    val seen = store()
    seen.clearOnSignOut(h.session, backgroundScope)
    runCurrent()

    h.session.restore()
    runCurrent()

    assertTrue(seen.isSeen("p1"))
  }

  @Test
  fun withASaverTheLaunchPruneIsWrittenAtOnce() = runTest {
    store().record("old", null)
    clock.now += 91.days

    SeenStore(file, clock, backgroundScope)

    assertEquals(0, store().size)
    assertFalse(file.read()!!.contains("old"))
  }

  @Test
  fun withASaverAClearIsWrittenWithoutWaitingForTheDebounce() = runBlocking {
    store().record("p1", "aa11")
    val scope = CoroutineScope(SupervisorJob())
    try {
      val seen = SeenStore(file, clock, scope)
      withTimeout(2_000) { while (!seen.isSeen("p1")) yield() }
      delay(100)

      seen.clear()

      withTimeout(SeenStore.SAVE_DELAY / 2) { while (file.read()!!.contains("p1")) delay(10) }
    } finally {
      scope.cancel()
    }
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
  fun anUnreadableFileStartsEmpty() {
    file.write("{not json")

    assertEquals(0, store().size)
  }

  @Test
  fun aFullStoreLoadsAndRecordsQuickly() {
    val at = clock.now.epochSeconds - SeenStore.LIMIT
    val text = (0 until SeenStore.LIMIT).joinToString(",", """{"version":1,"posts":[""", "]}") {
      """{"i":"${10_000_000 + it}","m":"${it.toString().padStart(32, '0')}","t":${at + it}}"""
    }

    val started = TimeSource.Monotonic.markNow()
    val loaded = SeenStore(InMemoryTextFile(text), clock)
    val loading = started.elapsedNow()
    val recording = TimeSource.Monotonic.measureTime { loaded.record("new", null) }
    val looking = TimeSource.Monotonic.measureTime { loaded.isSeen("other", "f".repeat(32)) }

    assertEquals(SeenStore.LIMIT, loaded.size)
    assertTrue(loaded.isSeen("new"))
    assertFalse(loaded.isSeen("10000000"))
    println(
      "seen.json, ${SeenStore.LIMIT} posts: ${text.length / 1024} KB; load ${loading.inWholeMilliseconds} ms, " +
        "record ${recording.inWholeMilliseconds} ms, first md5 lookup ${looking.inWholeMilliseconds} ms",
    )
    assertTrue(loading < 5.seconds, "loading took $loading")
  }

  @Test
  fun atLimitRecording100PostsMatchesExpectedLookupsEvictionOrderAndRevision() = runTest {
    val base = clock.now - SeenStore.LIMIT.seconds
    val text = (0 until SeenStore.LIMIT).joinToString(",", """{"version":1,"pruned":${clock.now.epochSeconds},"posts":[""", "]}") {
      """{"i":"p$it","m":"${it.toString().padStart(32, '0')}","t":${base.epochSeconds + it}}"""
    }
    val seen = SeenStore(InMemoryTextFile(text), clock, backgroundScope)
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

  @Test
  fun seenJsonIsWrittenByteForByteAsExpectedAndPruneAtLaunchDropsTheSamePosts() {
    val t0 = clock.now.epochSeconds
    val seen = store(limit = 4)
    assertEquals("""{"version":1,"pruned":$t0}""", file.read())

    clock.now += 10.seconds
    seen.record("p1", "AA11")
    clock.now += 10.seconds
    seen.record("p2", null)
    clock.now += 10.seconds
    seen.record("p3", "cc33")
    clock.now += 10.seconds
    seen.record("p1", null)
    clock.now += 10.seconds
    seen.record("p4", "dd44")
    clock.now += 10.seconds
    seen.record("p5", "ee55")

    val hex = "0".repeat(63) + "1"
    val picture = HashedPost("p1", PreviewHash.decode(hex)!!, parentId = "parent-1", created = Instant.fromEpochSeconds(1_704_067_200))
    seen.recordPicture(picture)

    val expectedBeforePrune =
      """{"version":1,"pruned":$t0,"posts":[""" +
        """{"i":"p3","m":"cc33","t":${t0 + 30}},""" +
        """{"i":"p1","m":"AA11","t":${t0 + 40}},""" +
        """{"i":"p4","m":"dd44","t":${t0 + 50}},""" +
        """{"i":"p5","m":"ee55","t":${t0 + 60}}""" +
        """],"pictures":[{"i":"p1","h":"$hex","p":"parent-1","c":1704067200}]}"""
    assertEquals(expectedBeforePrune, file.read())

    clock.now += 60.days
    val freshAt = clock.now.epochSeconds
    seen.record("fresh", "ff66")

    clock.now += 31.days
    val prunedAt = clock.now.epochSeconds
    val relaunched = store(limit = 4)

    val expectedAfterPrune =
      """{"version":1,"pruned":$prunedAt,"posts":[{"i":"fresh","m":"ff66","t":$freshAt}],""" +
        """"pictures":[{"i":"p1","h":"$hex","p":"parent-1","c":1704067200}]}"""
    assertEquals(expectedAfterPrune, file.read())
    assertEquals(1, relaunched.size)
    assertFalse(relaunched.isSeen("p1", "aa11"))
    assertFalse(relaunched.isSeen("p4", "dd44"))
    assertFalse(relaunched.isSeen("p5", "ee55"))
    assertTrue(relaunched.isSeen("fresh", "ff66"))
    assertEquals(picture, relaunched.picture("p1"))
  }

  @Test
  fun sharedMd5SurvivesOneEvictionAndClearsWhenLastHolderIsEvicted() {
    val seen = store(limit = 3)
    seen.record("p1", "aa11")
    val t1 = clock.now
    clock.now += 1.minutes
    seen.record("p2", "AA11")
    val t2 = clock.now
    clock.now += 1.minutes
    seen.record("p3", "bb22")

    clock.now += 1.minutes
    seen.record("p4", "cc33")
    assertNull(seen.lastSeen("p1"))
    assertEquals(t2, seen.lastSeen("other", "aa11"))
    assertTrue(t2 > t1)

    clock.now += 1.minutes
    seen.record("p5", "dd44")
    assertNull(seen.lastSeen("p2"))
    assertNull(seen.lastSeen("other", "aa11"))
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

  private class RecordingTextFile(private var text: String? = null, var failNextWrite: Boolean = false) : TextFile {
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
  fun backgroundSaverRetriesOnNextTriggerAfterWriteFailure() = runTest {
    val t0 = clock.now.epochSeconds
    val initial = """{"version":1,"pruned":$t0,"posts":[{"i":"p1","m":"aa11","t":$t0}]}"""
    val flaky = RecordingTextFile(initial, failNextWrite = true)

    val seen = SeenStore(flaky, clock, backgroundScope, io = StandardTestDispatcher(testScheduler))
    runCurrent()

    seen.clear()
    runCurrent()
    assertEquals(1, flaky.attempts)
    assertEquals(initial, flaky.read())

    advanceTimeBy(SeenStore.SAVE_DELAY)
    runCurrent()
    assertEquals(2, flaky.attempts)
    assertEquals("""{"version":1,"pruned":$t0}""", flaky.read())
  }

  @Test
  fun recordingTheSamePictureAgainDoesNotBumpRevisionOrRewrite() {
    val t0 = clock.now.epochSeconds
    val tracked = RecordingTextFile("""{"version":1,"pruned":$t0}""")
    val seen = SeenStore(tracked, clock)
    val hex = "0".repeat(63) + "1"
    val picture = HashedPost("p1", PreviewHash.decode(hex)!!, parentId = null, created = null)

    seen.recordPicture(picture)
    val revisionAfterFirst = seen.revision.value
    assertEquals(1, tracked.attempts)

    seen.recordPicture(picture)
    assertEquals(revisionAfterFirst, seen.revision.value)
    assertEquals(1, tracked.attempts)
  }
}
