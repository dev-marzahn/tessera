package dev.marzahn.sankaku.features.post

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import dev.marzahn.sankaku.api.dto.PostDto
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Stable
internal class VideoOpening(private val player: VideoPlayback, restored: VideoPlace?) {
  var keepPaused by mutableStateOf(restored?.paused == true)

  var attempt by mutableIntStateOf(0)
    private set

  private var resumeAt = restored?.at ?: 0f
  private var opened by mutableStateOf("")

  fun failedOn(url: String): Boolean = player.failed && url == opened

  fun retry() {
    if (player.position > 0f) resumeAt = player.position
    attempt++
  }

  suspend fun openAndFollow(cacheKey: String, latestUrl: () -> String, playing: () -> Boolean) = coroutineScope {
    fun open() {
      opened = latestUrl()
      player.open(opened, cacheKey, playing() && !keepPaused)
    }
    open()
    var pendingSeek: Float? = resumeAt.takeIf { it > 0f }
    val resume = pendingSeek?.let { to ->
      launch {
        if (loads()) {
          player.seekTo(to)
          pendingSeek = null
        }
      }
    }
    snapshotFlow { player.failed && latestUrl() != opened }.collect { failed ->
      if (!failed) return@collect
      resume?.cancel()
      val at = pendingSeek ?: player.position
      pendingSeek = at
      open()
      if (loads()) {
        player.seekTo(at)
        pendingSeek = null
      }
    }
  }

  private suspend fun loads(): Boolean {
    snapshotFlow { player.duration > 0.0 || player.failed }.first { it }
    return !player.failed
  }
}

@Composable
internal fun rememberVideoOpening(
  player: VideoPlayback,
  post: PostDto,
  url: String,
  play: Boolean,
  volume: Float,
  restored: () -> VideoPlace?,
): VideoOpening {
  val source = videoSource(url)
  val latestUrl by rememberUpdatedState(url)
  val playing by rememberUpdatedState(play)
  val opening = remember(player, source) { VideoOpening(player, restored()) }
  LaunchedEffect(opening, opening.attempt) {
    player.volume = volume
    opening.openAndFollow(videoCacheKey(post, source), { latestUrl }, { playing })
  }
  return opening
}
