package dev.marzahn.sankaku.testing

import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant

internal class TestClock(initial: Instant = DEFAULT_INSTANT) : Clock {
  var now: Instant = initial
    private set

  override fun now(): Instant = now

  fun advanceBy(duration: Duration) {
    now += duration
  }

  companion object {
    val DEFAULT_INSTANT: Instant = Instant.parse("2026-11-01T12:00:00Z")
  }
}
