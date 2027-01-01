package dev.marzahn.sankaku.features.grid

import androidx.compose.ui.geometry.Offset
import dev.marzahn.sankaku.testing.TimedSwipe
import org.junit.jupiter.api.Tag
import kotlin.test.Test
import kotlin.test.assertEquals

@Tag("heavy")
@Tag("viewer")
class SwipeReleaseTest {
  @Test
  fun aSwipeOnThatSlowsAtTheEndStaysOnTheNextPost() = phoneViewerTest {
    val swipe = TimedSwipe.SlowsPastHalf
    showViewer(*ViewerPosts.gridful.take(3).toTypedArray())
    openToPeek()
    val finger = press(Offset(swipe.startX, pictureAboveTheSheet().y))
    finger.moveWithinAFrame(swipe.moves)
    finger.lift(swipe.liftMillis)
    frames(SETTLE_FRAMES)
    assertEquals(1, shownIndex)
  }

  private companion object {
    const val SETTLE_FRAMES = 60
  }
}
