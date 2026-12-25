package dev.marzahn.sankaku.features.post

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal class FailingPlayback : VideoPlayback {
  var failNext = true
  val opens = mutableListOf<String>()
  val seeks = mutableListOf<Float>()
  override var failed by mutableStateOf(false)
  override var hasMedia by mutableStateOf(false)
  override val isPlaying = false
  override var firstFrameShown by mutableStateOf(false)
  override var duration by mutableStateOf(0.0)
  override var position by mutableStateOf(0f)
  override var volume = 1f
  override var dragging = false

  override fun open(url: String, cacheKey: String, play: Boolean) {
    opens += url
    firstFrameShown = false
    position = 0f
    failed = failNext
    duration = if (failNext) 0.0 else 10.0
  }

  override fun play() = Unit

  override fun pause() = Unit

  override fun seekTo(fraction: Float) {
    seeks += fraction
    position = fraction
  }

  override fun release() = Unit
}
