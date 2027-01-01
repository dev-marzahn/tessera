package dev.marzahn.sankaku.features.post

import android.app.Activity
import android.content.ComponentCallbacks2
import android.view.TextureView
import androidx.media3.common.Player
import dev.marzahn.sankaku.LowMemoryTrim
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class VideoPlayerPoolTest {
  private class FakePlayer(val id: Int) {
    var resets = 0
    var destroyed = false
  }

  private class FakePooledExoPlayer(val id: Int) : PooledExoPlayer {
    override var playWhenReady: Boolean = false
    override var volume: Float = 1f
    override var isScrubbingModeEnabled: Boolean = false
    override var isPlaying: Boolean = false
    override var playbackState: Int = Player.STATE_IDLE
    override var durationMs: Long = 10_000L
    override var currentPositionMs: Long = 0L
    override var videoAspectRatio: Float = 16f / 9f

    val listeners = mutableListOf<Player.Listener>()
    var handlesAudioFocus: Boolean = false
    var usesExactSeek: Boolean = true
    var attachedView: TextureView? = null
    var clearedSurfaceCount: Int = 0
    var clearedTextureView: TextureView? = null
    var mediaUrl: String? = null
    var stoppedCount: Int = 0
    var destroyed: Boolean = false
    var seekCount: Int = 0
    var playCount: Int = 0
    var pauseCount: Int = 0

    override fun addListener(listener: Player.Listener) {
      listeners += listener
    }

    override fun removeListener(listener: Player.Listener) {
      listeners -= listener
    }

    override fun setAudioFocus(handleFocus: Boolean) {
      handlesAudioFocus = handleFocus
    }

    override fun setExactSeek(exact: Boolean) {
      usesExactSeek = exact
    }

    override fun setVideoTextureView(view: TextureView) {
      attachedView = view
    }

    override fun clearVideoTextureView(view: TextureView) {
      clearedTextureView = view
      if (attachedView === view) attachedView = null
    }

    override fun clearVideoSurface() {
      clearedSurfaceCount++
      attachedView = null
    }

    override fun openMedia(url: String, cacheKey: String, play: Boolean) {
      mediaUrl = url
      playWhenReady = play
      playbackState = Player.STATE_READY
      isPlaying = play
      listeners.toList().forEach { it.onPlaybackStateChanged(Player.STATE_READY) }
    }

    override fun prepare() {
      playbackState = Player.STATE_READY
    }

    override fun play() {
      playCount++
      playWhenReady = true
      isPlaying = true
    }

    override fun pause() {
      pauseCount++
      playWhenReady = false
      isPlaying = false
    }

    override fun stop() {
      stoppedCount++
      isPlaying = false
      playbackState = Player.STATE_IDLE
    }

    override fun clearMediaItems() {
      mediaUrl = null
      currentPositionMs = 0L
    }

    override fun seekTo(positionMs: Long) {
      seekCount++
      currentPositionMs = positionMs
    }

    override fun destroy() {
      destroyed = true
    }
  }

  private class TestHarness(maxIdle: Int = 3) {
    val created = mutableListOf<FakePlayer>()
    val destroyed = mutableListOf<FakePlayer>()
    var pendingDrain: (() -> Unit)? = null

    val pool = VideoPlayerPool(
      maxIdle = maxIdle,
      create = { FakePlayer(created.size + 1).also { created += it } },
      reset = { it.resets++ },
      destroy = {
        it.destroyed = true
        destroyed += it
      },
      scheduleDrain = { run ->
        pendingDrain = run
        DrainCancel { if (pendingDrain === run) pendingDrain = null }
      },
    )

    fun fireDrain() {
      val run = pendingDrain ?: return
      pendingDrain = null
      run()
    }
  }

  @Test
  fun swipingAcrossTenBackToBackVideoPagesBuildsAtMostTwoAndReleasesNone() {
    val harness = TestHarness(maxIdle = 3)
    harness.pool.hold()

    var current = harness.pool.acquire()
    repeat(9) {
      val next = harness.pool.acquire()
      harness.pool.returnPlayer(current)
      current = next
    }
    harness.pool.returnPlayer(current)

    assertEquals(2, harness.created.size)
    assertTrue(harness.destroyed.isEmpty())
    assertEquals(2, harness.pool.idleCount)
    assertEquals(10, harness.created.sumOf { it.resets })

    harness.pool.unhold()
    harness.fireDrain()
    assertEquals(2, harness.destroyed.size)
    assertEquals(0, harness.pool.idleCount)
  }

  @Test
  fun swipingAcrossTenVideosSeparatedByImagesBuildsOnlyOnePlayer() {
    val harness = TestHarness(maxIdle = 3)
    harness.pool.hold()

    repeat(10) {
      val player = harness.pool.acquire()
      harness.pool.returnPlayer(player)
    }

    assertEquals(1, harness.created.size)
    assertTrue(harness.destroyed.isEmpty())
    assertEquals(1, harness.pool.idleCount)

    harness.pool.unhold()
    harness.fireDrain()
    assertEquals(1, harness.destroyed.size)
    assertEquals(0, harness.pool.idleCount)
  }

  @Test
  fun swipingAcrossTenVideosWithScrubPreviewBuildsAtMostPoolSize() {
    val harness = TestHarness(maxIdle = 3)
    harness.pool.hold()

    var main = harness.pool.acquire()
    var preview = harness.pool.acquire()
    repeat(9) {
      val nextMain = harness.pool.acquire()
      harness.pool.returnPlayer(main)
      harness.pool.returnPlayer(preview)
      main = nextMain
      preview = harness.pool.acquire()
    }
    harness.pool.returnPlayer(main)
    harness.pool.returnPlayer(preview)

    assertEquals(3, harness.created.size)
    assertTrue(harness.destroyed.isEmpty())
    assertEquals(3, harness.pool.idleCount)

    harness.pool.unhold()
    harness.fireDrain()
    assertEquals(3, harness.destroyed.size)
    assertEquals(0, harness.pool.idleCount)
  }

  @Test
  fun switchingBetweenKeptPostTabsCancelsDrainAndReusesPlayer() {
    val harness = TestHarness(maxIdle = 3)
    harness.pool.hold()
    val first = harness.pool.acquire()
    harness.pool.returnPlayer(first)
    harness.pool.unhold()

    assertTrue(harness.destroyed.isEmpty())
    assertTrue(harness.pendingDrain != null)

    harness.pool.hold()
    assertNull(harness.pendingDrain)
    val second = harness.pool.acquire()
    assertEquals(first.id, second.id)
    assertEquals(1, harness.created.size)
    assertTrue(harness.destroyed.isEmpty())
  }

  @Test
  fun unholdBeforeReturnStillKeepsPlayerUntilDrainOrNextHold() {
    val harness = TestHarness(maxIdle = 3)
    harness.pool.hold()
    val first = harness.pool.acquire()
    harness.pool.unhold()
    harness.pool.returnPlayer(first)

    assertTrue(harness.destroyed.isEmpty())
    assertEquals(1, harness.pool.idleCount)

    harness.fireDrain()
    assertEquals(listOf(first), harness.destroyed)
    assertEquals(0, harness.pool.idleCount)
  }

  @Test
  fun unholdWithoutMatchingHoldFailsLoudly() {
    val harness = TestHarness(maxIdle = 3)
    assertFailsWith<IllegalStateException> { harness.pool.unhold() }

    harness.pool.hold()
    harness.pool.unhold()
    assertFailsWith<IllegalStateException> { harness.pool.unhold() }
  }

  @Test
  fun backgroundReleasesIdlePlayersImmediatelyAndDestroysLaterReturns() {
    val harness = TestHarness(maxIdle = 3)
    harness.pool.hold()
    val p1 = harness.pool.acquire()
    val p2 = harness.pool.acquire()
    harness.pool.returnPlayer(p1)

    harness.pool.onBackground()
    assertEquals(listOf(p1), harness.destroyed)
    assertEquals(0, harness.pool.idleCount)

    harness.pool.returnPlayer(p2)
    assertEquals(listOf(p1, p2), harness.destroyed)

    harness.pool.onForeground()
    val p3 = harness.pool.acquire()
    harness.pool.returnPlayer(p3)
    assertEquals(1, harness.pool.idleCount)
  }

  @Test
  fun playerReturnedOutsideAnyViewerIsDestroyedImmediately() {
    val harness = TestHarness(maxIdle = 3)
    val player = harness.pool.acquire()
    harness.pool.returnPlayer(player)

    assertEquals(listOf(player), harness.destroyed)
    assertEquals(0, harness.pool.idleCount)
  }

  @Test
  fun returningMorePlayersThanCapacityDestroysExcess() {
    val harness = TestHarness(maxIdle = 2)
    harness.pool.hold()
    val p1 = harness.pool.acquire()
    val p2 = harness.pool.acquire()
    val p3 = harness.pool.acquire()

    harness.pool.returnPlayer(p1)
    harness.pool.returnPlayer(p2)
    harness.pool.returnPlayer(p3)

    assertEquals(2, harness.pool.idleCount)
    assertEquals(listOf(p3), harness.destroyed)
  }

  @Test
  fun exoVideoPlaybackReleaseClearsSurfaceRemovesListenerResetsAndReusesPlayer() {
    val created = mutableListOf<FakePooledExoPlayer>()
    val pool = VideoPlayerPool<PooledExoPlayer>(
      maxIdle = 3,
      create = { FakePooledExoPlayer(created.size + 1).also { created += it } },
      reset = ::resetPlayer,
      destroy = PooledExoPlayer::destroy,
      scheduleDrain = { DrainCancel {} },
    )
    pool.hold()

    val first = ExoVideoPlayback(PlayerLease(pool.acquire(), pool::returnPlayer))
    val underlying = created.single()
    assertEquals(1, underlying.listeners.size)

    val view = TextureView(Activity())
    first.attachSurface(view)
    assertSame(view, underlying.attachedView)

    first.open("https://example.invalid/a.mp4", "a", play = true)
    first.volume = 0.25f
    first.dragging = true
    first.seekTo(0.5f)
    assertEquals(0.25f, underlying.volume)
    assertTrue(underlying.handlesAudioFocus)
    assertTrue(underlying.isScrubbingModeEnabled)
    assertFalse(underlying.usesExactSeek)
    assertEquals(5_000L, underlying.currentPositionMs)

    first.release()

    assertTrue(underlying.listeners.isEmpty())
    assertSame(view, underlying.clearedTextureView)
    assertNull(underlying.attachedView)
    assertEquals(1, underlying.clearedSurfaceCount)
    assertFalse(underlying.destroyed)
    assertEquals(1, pool.idleCount)
    assertFalse(underlying.playWhenReady)
    assertNull(underlying.mediaUrl)
    assertEquals(0L, underlying.currentPositionMs)
    assertEquals(1f, underlying.volume)
    assertFalse(underlying.handlesAudioFocus)
    assertFalse(underlying.isScrubbingModeEnabled)
    assertTrue(underlying.usesExactSeek)

    val seeksBefore = underlying.seekCount
    val playsBefore = underlying.playCount
    val pausesBefore = underlying.pauseCount
    first.volume = 0.1f
    first.dragging = false
    first.play()
    first.pause()
    first.seekTo(0.9f)
    first.open("https://example.invalid/dead.mp4", "dead", play = true)
    first.attachSurface(view)
    first.release()

    assertEquals(1f, underlying.volume)
    assertEquals(seeksBefore, underlying.seekCount)
    assertEquals(playsBefore, underlying.playCount)
    assertEquals(pausesBefore, underlying.pauseCount)
    assertNull(underlying.mediaUrl)
    assertNull(underlying.attachedView)
    assertEquals(1, pool.idleCount)

    val second = ExoVideoPlayback(PlayerLease(pool.acquire(), pool::returnPlayer))
    assertEquals(1, created.size)
    assertEquals(0f, second.position)
    assertEquals(1f, second.volume)
    assertFalse(second.dragging)
    assertFalse(second.hasMedia)
    assertEquals(1, underlying.listeners.size)
  }

  @Test
  fun activityStopDrainsPoolUnlessChangingConfigurations() {
    val created = mutableListOf<FakePooledExoPlayer>()
    val pool = VideoPlayerPool<PooledExoPlayer>(
      maxIdle = 3,
      create = { FakePooledExoPlayer(created.size + 1).also { created += it } },
      reset = ::resetPlayer,
      destroy = PooledExoPlayer::destroy,
      scheduleDrain = { DrainCancel {} },
    )
    val observer = PoolActivityObserver(
      onForeground = pool::onForeground,
      onBackground = pool::onBackground,
    )
    val normalActivity = object : Activity() {
      override fun isChangingConfigurations(): Boolean = false
    }
    val rotatingActivity = object : Activity() {
      override fun isChangingConfigurations(): Boolean = true
    }

    pool.hold()
    val first = pool.acquire()
    pool.returnPlayer(first)
    assertEquals(1, pool.idleCount)

    observer.onActivityStopped(rotatingActivity)
    assertEquals(1, pool.idleCount)
    assertFalse(created[0].destroyed)

    observer.onActivityStopped(normalActivity)
    assertEquals(0, pool.idleCount)
    assertTrue(created[0].destroyed)

    observer.onActivityStarted(normalActivity)
    val second = pool.acquire()
    pool.returnPlayer(second)
    assertEquals(1, pool.idleCount)
    assertFalse(created[1].destroyed)
  }

  @Test
  @Suppress("DEPRECATION")
  fun lowMemoryTrimReleasesIdlePlayersAndKeepsPlayingPlayer() {
    val harness = TestHarness(maxIdle = 3)
    val observer = LowMemoryTrim(harness.pool::releaseIdle)

    harness.pool.hold()
    val idlePlayer = harness.pool.acquire()
    val playingPlayer = harness.pool.acquire()
    harness.pool.returnPlayer(idlePlayer)
    assertEquals(1, harness.pool.idleCount)

    observer.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE)
    assertEquals(1, harness.pool.idleCount)
    assertFalse(idlePlayer.destroyed)
    assertFalse(playingPlayer.destroyed)

    observer.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
    assertEquals(0, harness.pool.idleCount)
    assertTrue(idlePlayer.destroyed)
    assertFalse(playingPlayer.destroyed)

    harness.pool.returnPlayer(playingPlayer)
    assertEquals(1, harness.pool.idleCount)
    assertFalse(playingPlayer.destroyed)

    observer.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
    assertEquals(0, harness.pool.idleCount)
    assertTrue(playingPlayer.destroyed)
  }
}
