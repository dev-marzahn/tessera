package dev.marzahn.sankaku.tabs

import androidx.compose.animation.core.animate
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val ANIMATED_VIEWPORTS = 2

@Stable
internal class ScrolledStrip(val layout: TabStripLayout, scrolled: Int) {
  private var position by mutableFloatStateOf(scrolled.toFloat())

  val scrolled: Int get() = position.roundToInt()

  fun scrollBy(delta: Float): Float {
    val from = position
    val unbounded = from + delta
    position = unbounded.coerceIn(0f, layout.maxScroll.toFloat())
    return if (position == unbounded) delta else position - from
  }

  fun distanceTo(id: TabId): Float = layout.revealing(id, scrolled) - position

  fun carriedOverTo(next: TabStripLayout, active: TabId): ScrolledStrip {
    val inPlace = next.keepingInPlace(layout, scrolled).coerceIn(0, next.maxScroll)
    val follows = layout.viewport <= 0 || layout.showsWhole(active, scrolled)
    return ScrolledStrip(next, if (follows) next.revealing(active, inPlace) else inPlace)
  }
}

internal class TabStripScroll(private val scope: CoroutineScope) {
  var shown = ScrolledStrip(TabStripLayout.Empty, scrolled = 0)
    private set

  val scrollable = ScrollableState { delta -> shown.scrollBy(delta) }

  fun show(strip: ScrolledStrip) {
    shown = strip
  }

  fun scrollByHand(delta: Float) {
    scope.launch(start = CoroutineStart.UNDISPATCHED) { scrollable.stopScroll(MutatePriority.UserInput) }
    scrollable.dispatchRawDelta(delta)
  }

  suspend fun reveal(id: TabId) {
    if (shown.layout.showsWhole(id, shown.scrolled)) return
    scrollable.scroll {
      val animated = (shown.layout.viewport * ANIMATED_VIEWPORTS).toFloat()
      val distance = shown.distanceTo(id)
      scrollBy(distance - distance.coerceIn(-animated, animated))
      var covered = 0f
      animate(0f, shown.distanceTo(id)) { value, _ -> covered += scrollBy(value - covered) }
      scrollBy(shown.distanceTo(id))
    }
  }
}
