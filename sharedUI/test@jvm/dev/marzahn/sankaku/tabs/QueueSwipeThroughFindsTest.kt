package dev.marzahn.sankaku.tabs

import androidx.compose.animation.core.snap
import kotlinx.coroutines.test.TestScope
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class QueueSwipeThroughFindsTest {
  private val here = TabsController().activeTab.id

  private fun swipe(waysThroughFinds: SwipeWays) = QueueSwipeState(TestScope(), snap()) { true }.apply {
    ways = SwipeWays.Both
    width = 400
    this.waysThroughFinds = waysThroughFinds
  }

  @Test
  fun aSwipeGoesThroughFindsOnlyTowardsThem() {
    val swipe = swipe(SwipeWays(back = false, forward = true))
    swipe.start()
    assertFalse(swipe.goesThroughFinds(here))

    swipe.dragBy(-40f)
    assertTrue(swipe.goesThroughFinds(here))

    swipe.dragBy(80f)
    assertFalse(swipe.goesThroughFinds(here))
  }

  @Test
  fun predictiveBackNeverGoesThroughFinds() {
    val swipe = swipe(SwipeWays.Both)
    swipe.pullBack(progress = 0.5f)
    assertFalse(swipe.goesThroughFinds(here))

    swipe.start()
    assertTrue(swipe.goesThroughFinds(here))
  }
}
