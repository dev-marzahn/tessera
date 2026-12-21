package dev.marzahn.sankaku.features.post

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.LoudnessCodecController
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dev.marzahn.sankaku.data.CacheSettings
import dev.marzahn.sankaku.images.registerLowMemoryTrim
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import org.koin.mp.KoinPlatform

@OptIn(UnstableApi::class)
private object VideoDiskCache {
  private var cache: SimpleCache? = null
  private var evictor: ResizableLruEvictor? = null

  fun resize(bytes: Long) {
    val (built, lru) = synchronized(this) { (cache ?: return) to evictor!! }
    lru.resize(built, bytes)
  }

  @Synchronized
  fun get(): SimpleCache = cache ?: run {
    val koin = KoinPlatform.getKoin()
    val storage = koin.get<VideoCacheStorage>()
    val lru = ResizableLruEvictor(koin.get<CacheSettings>().videoBytes.value).also { evictor = it }
    SimpleCache(storage.folder, lru, storage.database).also { cache = it }
  }
}

private const val VIDEO_TARGET_BUFFER_BYTES = 4 * 1024 * 1024
private const val POOL_MAX_IDLE = 3
private const val POOL_DRAIN_DELAY_MS = 500L

private val MovieAudio = AudioAttributes.Builder()
  .setUsage(C.USAGE_MEDIA)
  .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
  .build()

internal interface PooledExoPlayer {
  var playWhenReady: Boolean
  var volume: Float
  var isScrubbingModeEnabled: Boolean
  val isPlaying: Boolean
  val playbackState: Int
  val durationMs: Long
  val currentPositionMs: Long
  val videoAspectRatio: Float

  fun addListener(listener: Player.Listener)
  fun removeListener(listener: Player.Listener)
  fun setAudioFocus(handleFocus: Boolean)
  fun setExactSeek(exact: Boolean)
  fun setVideoTextureView(view: TextureView)
  fun clearVideoTextureView(view: TextureView)
  fun clearVideoSurface()
  fun openMedia(url: String, cacheKey: String, play: Boolean)
  fun prepare()
  fun play()
  fun pause()
  fun stop()
  fun clearMediaItems()
  fun seekTo(positionMs: Long)
  fun destroy()
}

@OptIn(UnstableApi::class)
private class ExoPlayerAdapter(private val exo: ExoPlayer) : PooledExoPlayer {
  override var playWhenReady: Boolean
    get() = exo.playWhenReady
    set(value) {
      exo.playWhenReady = value
    }

  override var volume: Float
    get() = exo.volume
    set(value) {
      exo.volume = value
    }

  override var isScrubbingModeEnabled: Boolean
    get() = exo.isScrubbingModeEnabled
    set(value) {
      exo.isScrubbingModeEnabled = value
    }

  override val isPlaying: Boolean get() = exo.isPlaying
  override val playbackState: Int get() = exo.playbackState
  override val durationMs: Long get() = exo.duration
  override val currentPositionMs: Long get() = exo.currentPosition
  override val videoAspectRatio: Float get() = exo.videoSize.aspectRatio()

  override fun addListener(listener: Player.Listener) = exo.addListener(listener)
  override fun removeListener(listener: Player.Listener) = exo.removeListener(listener)
  override fun setAudioFocus(handleFocus: Boolean) = exo.setAudioAttributes(MovieAudio, handleFocus)
  override fun setExactSeek(exact: Boolean) =
    exo.setSeekParameters(if (exact) SeekParameters.EXACT else SeekParameters.CLOSEST_SYNC)
  override fun setVideoTextureView(view: TextureView) = exo.setVideoTextureView(view)
  override fun clearVideoTextureView(view: TextureView) = exo.clearVideoTextureView(view)
  override fun clearVideoSurface() = exo.clearVideoSurface()

  override fun openMedia(url: String, cacheKey: String, play: Boolean) {
    exo.setMediaItem(MediaItem.Builder().setUri(url).setCustomCacheKey(cacheKey).build())
    exo.playWhenReady = play
    exo.prepare()
  }

  override fun prepare() = exo.prepare()
  override fun play() = exo.play()
  override fun pause() = exo.pause()
  override fun stop() = exo.stop()
  override fun clearMediaItems() = exo.clearMediaItems()
  override fun seekTo(positionMs: Long) = exo.seekTo(positionMs)
  override fun destroy() = exo.release()
}

internal fun resetPlayer(player: PooledExoPlayer) {
  player.playWhenReady = false
  player.stop()
  player.clearMediaItems()
  player.clearVideoSurface()
  player.isScrubbingModeEnabled = false
  player.setExactSeek(true)
  player.volume = 1f
  player.setAudioFocus(false)
}

internal class PoolActivityObserver(
  private val onForeground: () -> Unit,
  private val onBackground: () -> Unit,
) : Application.ActivityLifecycleCallbacks {
  private var startedActivities = 0

  override fun onActivityStarted(activity: Activity) {
    if (startedActivities++ == 0) onForeground()
  }

  override fun onActivityStopped(activity: Activity) {
    if (activity.isChangingConfigurations) return
    startedActivities = (startedActivities - 1).coerceAtLeast(0)
    if (startedActivities == 0) onBackground()
  }

  override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
  override fun onActivityResumed(activity: Activity) = Unit
  override fun onActivityPaused(activity: Activity) = Unit
  override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
  override fun onActivityDestroyed(activity: Activity) = Unit
}

@OptIn(UnstableApi::class)
private class AudioWithoutLoudnessRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
  override fun buildAudioRenderers(
    context: Context,
    extensionRendererMode: Int,
    mediaCodecSelector: MediaCodecSelector,
    enableDecoderFallback: Boolean,
    audioSink: AudioSink,
    eventHandler: Handler,
    eventListener: AudioRendererEventListener,
    out: ArrayList<Renderer>,
  ) {
    val noLoudnessController: LoudnessCodecController? = null
    out.add(
      MediaCodecAudioRenderer(
        context,
        codecAdapterFactory,
        mediaCodecSelector,
        enableDecoderFallback,
        eventHandler,
        eventListener,
        audioSink,
        noLoudnessController,
      ),
    )
  }
}

private object AndroidVideoPlayerPool : VideoPlayerPoolHold {
  private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
  private val pool: VideoPlayerPool<PooledExoPlayer> by lazy {
    val appContext = KoinPlatform.getKoin().get<Context>().applicationContext
    val created = VideoPlayerPool<PooledExoPlayer>(
      maxIdle = POOL_MAX_IDLE,
      create = { ExoPlayerAdapter(buildPlayer(appContext)) },
      reset = ::resetPlayer,
      destroy = PooledExoPlayer::destroy,
      scheduleDrain = { run ->
        val task = Runnable { run() }
        mainHandler.postDelayed(task, POOL_DRAIN_DELAY_MS)
        DrainCancel { mainHandler.removeCallbacks(task) }
      },
    )
    (appContext as? Application)?.registerActivityLifecycleCallbacks(
      PoolActivityObserver(
        onForeground = created::onForeground,
        onBackground = created::onBackground,
      ),
    )
    registerLowMemoryTrim(appContext, created::releaseIdle)
    created
  }

  override fun hold() = pool.hold()

  override fun unhold() = pool.unhold()

  fun acquire(): PlayerLease<PooledExoPlayer> = PlayerLease(pool.acquire(), pool::returnPlayer)

  @OptIn(UnstableApi::class)
  private fun buildPlayer(appContext: Context): ExoPlayer =
    ExoPlayer.Builder(appContext, AudioWithoutLoudnessRenderersFactory(appContext))
    .setMediaSourceFactory(
      DefaultMediaSourceFactory(
        CacheDataSource.Factory()
          .setCache(VideoDiskCache.get())
          .setUpstreamDataSourceFactory(DefaultDataSource.Factory(appContext))
          .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR),
      ),
    )
    .setLoadControl(DefaultLoadControl.Builder().setTargetBufferBytes(VIDEO_TARGET_BUFFER_BYTES).build())
    .setAudioAttributes(MovieAudio, false)
    .setHandleAudioBecomingNoisy(true)
    .build()
    .apply { repeatMode = Player.REPEAT_MODE_ALL }
}

private fun VideoSize.aspectRatio(): Float =
  if (width > 0 && height > 0) width * pixelWidthHeightRatio / height else 0f

@Stable
internal class ExoVideoPlayback(
  private val lease: PlayerLease<PooledExoPlayer>,
) : VideoPlayback {
  private var attachedView: TextureView? = null
  private var handlesAudioFocus = false
  private var pausedInBackground = false

  override var hasMedia by mutableStateOf(false)
    private set
  override var isPlaying by mutableStateOf(false)
    private set
  override var playWhenReady by mutableStateOf(false)
    private set
  override var buffering by mutableStateOf(false)
    private set
  override var failed by mutableStateOf(false)
    private set
  override var firstFrameShown by mutableStateOf(false)
    private set
  override var duration by mutableDoubleStateOf(0.0)
    private set
  override var position by mutableFloatStateOf(0f)
    private set

  var aspectRatio by mutableFloatStateOf(0f)
    private set

  private var volumeState by mutableFloatStateOf(1f)
  override var volume: Float
    get() = volumeState
    set(value) {
      lease.use { player ->
        volumeState = value.coerceIn(0f, 1f)
        player.volume = volumeState
        val wantsFocus = volumeState > 0f
        if (handlesAudioFocus != wantsFocus) {
          handlesAudioFocus = wantsFocus
          player.setAudioFocus(wantsFocus)
        }
      }
    }

  private var draggingState by mutableStateOf(false)
  override var dragging: Boolean
    get() = draggingState
    set(value) {
      if (draggingState == value) return
      draggingState = value
      lease.use { player ->
        player.isScrubbingModeEnabled = value
        player.setExactSeek(!value)
      }
    }

  private val listener = object : Player.Listener {
    override fun onIsPlayingChanged(playing: Boolean) {
      isPlaying = playing
    }

    override fun onPlayWhenReadyChanged(play: Boolean, reason: Int) {
      playWhenReady = play
      updateBuffering()
    }

    override fun onPlaybackStateChanged(state: Int) {
      updateBuffering()
      if (state == Player.STATE_READY) {
        failed = false
        lease.use { player ->
          duration = player.durationMs.takeIf { it != C.TIME_UNSET }?.let { it / 1000.0 } ?: 0.0
          updateAspectRatio(player.videoAspectRatio)
        }
      }
    }

    override fun onPlayerError(error: PlaybackException) {
      failed = true
    }

    override fun onRenderedFirstFrame() {
      firstFrameShown = true
    }

    override fun onVideoSizeChanged(size: VideoSize) {
      updateAspectRatio(size.aspectRatio())
    }
  }

  init {
    lease.use { it.addListener(listener) }
  }

  private fun updateAspectRatio(ratio: Float) {
    if (ratio > 0f) aspectRatio = ratio
  }

  private fun updateBuffering() {
    buffering = lease.read(false) { it.playWhenReady && it.playbackState == Player.STATE_BUFFERING }
  }

  fun attachSurface(view: TextureView) {
    lease.use { player ->
      if (attachedView === view) return
      attachedView = view
      player.setVideoTextureView(view)
    }
  }

  fun detachSurface(view: TextureView) {
    if (attachedView === view) attachedView = null
    lease.use { it.clearVideoTextureView(view) }
  }

  override fun open(url: String, cacheKey: String, play: Boolean) {
    lease.use { player ->
      failed = false
      firstFrameShown = false
      duration = 0.0
      position = 0f
      player.openMedia(url, cacheKey, play)
      playWhenReady = play
      hasMedia = true
    }
  }

  override fun play() {
    lease.use { player ->
      if (player.playbackState == Player.STATE_IDLE) player.prepare()
      player.play()
    }
  }

  override fun pause() {
    lease.use { it.pause() }
  }

  override val playsOnReturn: Boolean get() = playWhenReady || pausedInBackground

  fun toBackground() {
    lease.use { player ->
      pausedInBackground = player.playWhenReady
      player.pause()
    }
  }

  fun toForeground() {
    if (pausedInBackground) play()
    pausedInBackground = false
  }

  override fun seekTo(fraction: Float) {
    lease.use { player ->
      if (duration <= 0.0) return
      position = fraction.coerceIn(0f, 1f)
      player.seekTo((position * duration * 1000).toLong())
    }
  }

  override fun release() {
    lease.release { player ->
      player.removeListener(listener)
      attachedView?.let(player::clearVideoTextureView)
      attachedView = null
    }
  }

  fun follow() {
    lease.use { player ->
      if (player.isPlaying && !dragging && duration > 0.0) {
        position = (player.currentPositionMs / 1000.0 / duration).toFloat().coerceIn(0f, 1f)
      }
    }
  }
}

internal actual val platformVideoPlayerPoolHold: VideoPlayerPoolHold = AndroidVideoPlayerPool

@Composable
internal actual fun rememberPlatformVideoPlayback(): VideoPlayback {
  val playback = remember { ExoVideoPlayback(AndroidVideoPlayerPool.acquire()) }
  LaunchedEffect(playback) {
    snapshotFlow { playback.isPlaying }.collectLatest { playing ->
      while (playing) withFrameMillis { playback.follow() }
    }
  }
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  DisposableEffect(lifecycle, playback) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_STOP -> playback.toBackground()
        Lifecycle.Event.ON_START -> playback.toForeground()
        else -> {}
      }
    }
    lifecycle.addObserver(observer)
    onDispose { lifecycle.removeObserver(observer) }
  }
  return playback
}

@Composable
internal actual fun VideoPlaybackSurface(playback: VideoPlayback, modifier: Modifier) {
  val exo = playback as ExoVideoPlayback
  Box(modifier, contentAlignment = Alignment.Center) {
    val ratio = exo.aspectRatio
    AndroidView(
      factory = { TextureView(it) },
      modifier = if (ratio > 0f) Modifier.aspectRatio(ratio) else Modifier,
      update = { exo.attachSurface(it) },
      onRelease = { exo.detachSurface(it) },
    )
  }
}

@OptIn(UnstableApi::class)
actual suspend fun clearVideoCache() {
  withContext(Dispatchers.IO) {
    val cache = VideoDiskCache.get()
    cache.keys.toList().forEach(cache::removeResource)
  }
}

actual val platformKeepsVideos: Boolean = true

@OptIn(UnstableApi::class)
actual suspend fun resizeVideoCache(bytes: Long) {
  withContext(Dispatchers.IO) { VideoDiskCache.resize(bytes) }
}

@OptIn(UnstableApi::class)
actual suspend fun videoCacheBytes(): Long {
  return withContext(Dispatchers.IO) { VideoDiskCache.get().cacheSpace }
}
