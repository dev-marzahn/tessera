package dev.marzahn.sankaku.queue

import dev.marzahn.sankaku.data.InMemoryTextFile
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class ViewingTest {
  private var now = Instant.parse("2026-11-13T12:00:00Z")
  private val ticking = SeenStore(InMemoryTextFile(), object : Clock {
    override fun now() = now.also { now += 1.seconds }
  })
  private val kept = Viewing(ticking)

  @Test
  fun movingOnFromThePostKeptRecordsNothing() {
    kept.current("p1", "aa11")
    kept.loaded("p1")

    kept.keeping("p1")
    kept.current("p2", null)
    kept.loaded("p2")
    kept.leave()

    assertFalse(ticking.isSeen("p1", "aa11"))
    assertTrue(ticking.isSeen("p2"))
  }

  @Test
  fun showingItAgainAfterTheKeepMakesItSeenSinceKept() {
    kept.current("p1", null)
    kept.loaded("p1")
    kept.keeping("p1")
    val keptAt = now
    now += 1.seconds

    kept.current("p2", null)
    kept.current("p1", null)
    kept.current("p2", null)

    assertTrue(ticking.seenSince("p1", null, keptAt))
  }
}
