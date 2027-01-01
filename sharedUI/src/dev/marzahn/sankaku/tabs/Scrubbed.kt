package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.Stable

@Stable
internal interface Scrubbed {
  val isLong: Boolean
  val fraction: Float
  val mark: Float? get() = null
  fun scrollTo(fraction: Float)
}
