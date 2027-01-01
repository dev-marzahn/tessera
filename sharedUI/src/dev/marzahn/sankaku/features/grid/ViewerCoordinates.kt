package dev.marzahn.sankaku.features.grid

import androidx.compose.runtime.RememberObserver
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates

internal class ViewerCoordinates : RememberObserver {
  var viewer: LayoutCoordinates? = null
  var bar: LayoutCoordinates? = null
  var sheet: LayoutCoordinates? = null
  var seekRow: LayoutCoordinates? = null
  var image: LayoutCoordinates? = null
  var seekTrack: LayoutCoordinates? = null

  fun inViewer(box: LayoutCoordinates?, clipBounds: Boolean = false): Rect? =
    withAttached(box) { origin, target -> origin.localBoundingBoxOf(target, clipBounds = clipBounds) }

  fun fromImage(at: Offset): Offset =
    withAttached(image) { origin, target -> origin.localPositionOf(target, at) } ?: Offset.Unspecified

  fun clear() {
    viewer = null
    bar = null
    sheet = null
    seekRow = null
    image = null
    seekTrack = null
  }

  override fun onRemembered() = Unit

  override fun onForgotten() = clear()

  override fun onAbandoned() = clear()

  private inline fun <T> withAttached(
    box: LayoutCoordinates?,
    read: (origin: LayoutCoordinates, target: LayoutCoordinates) -> T,
  ): T? {
    val origin = viewer?.takeIf { it.isAttached }
    val target = box?.takeIf { it.isAttached }
    return if (origin != null && target != null) read(origin, target) else null
  }
}
