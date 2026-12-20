package dev.marzahn.sankaku.queue

import dev.marzahn.sankaku.data.HashedPost
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PreviewHash
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class SeenStorePicturesTest {
  private class MovableClock(var now: Instant = Instant.parse("2026-11-01T12:00:00Z")) : Clock {
    override fun now() = now
  }

  private val clock = MovableClock()
  private val file = InMemoryTextFile()

  private fun store() = SeenStore(file, clock)

  private fun hash(bit: Int): PreviewHash {
    val hex = CharArray(64) { '0' }
    hex[63 - bit / 4] = "1248"[bit % 4]
    return PreviewHash.decode(hex.concatToString())!!
  }

  private fun picture(id: String, bit: Int = 0) =
    HashedPost(id, hash(bit), parentId = "parent-$id", created = Instant.parse("2024-01-01T00:00:00Z"))

  @Test
  fun aRecordedPictureIsKeptAndSurvivesARestart() {
    store().recordPicture(picture("p1", bit = 3))

    assertEquals(picture("p1", bit = 3), store().picture("p1"))
    assertNull(store().picture("p2"))
  }

  @Test
  fun recordingThePictureAgainChangesNothingAndANewOneReplacesIt() {
    val seen = store()
    seen.recordPicture(picture("p1"))
    val revision = seen.revision.value

    seen.recordPicture(picture("p1"))
    assertEquals(revision, seen.revision.value)

    seen.recordPicture(picture("p1", bit = 9))
    assertTrue(seen.revision.value > revision)
    assertEquals(picture("p1", bit = 9), store().picture("p1"))
  }

  @Test
  fun clearingForgetsThePicturesToo() {
    val seen = store()
    seen.record("p1", "aa11")
    seen.recordPicture(picture("p1"))

    seen.clear()

    assertNull(seen.picture("p1"))
    assertNull(store().picture("p1"))
  }

  @Test
  fun onlyTheNewestPicturesAreKept() = runTest {
    val seen = SeenStore(file, clock, backgroundScope, io = StandardTestDispatcher(testScheduler))
    repeat(SeenStore.PICTURES_LIMIT + 1) { seen.recordPicture(picture("p$it", bit = it % 256)) }

    assertNull(seen.picture("p0"))
    assertEquals(picture("p1", bit = 1), seen.picture("p1"))

    advanceTimeBy(SeenStore.SAVE_DELAY)
    runCurrent()
    val reloaded = store()
    assertNull(reloaded.picture("p0"))
    assertEquals(picture("p1", bit = 1), reloaded.picture("p1"))
  }
}
