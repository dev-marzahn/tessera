package dev.marzahn.sankaku.features.books

import androidx.compose.animation.core.snap
import dev.marzahn.sankaku.tabs.QueueSwipeState
import dev.marzahn.sankaku.tabs.SwipeWays
import dev.marzahn.sankaku.tabs.TabId
import kotlinx.coroutines.test.TestScope
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SwipeOffTest {
  private val item = TabId("item")
  private val intoFinds = SwipeWays(back = false, forward = true)

  private fun swipe(throughFinds: SwipeWays) = QueueSwipeState(TestScope(), snap()) { true }.apply {
    ways = SwipeWays.Both
    width = 400
    waysThroughFinds = throughFinds
    start()
  }

  @Test
  fun aBookFromAListKeepsItsPillOnlyOnASwipeThroughFinds() {
    val queue = swipe(throughFinds = intoFinds)
    val book = SwipeOff(queue, item)
    assertFalse(book.keepsThePill)

    queue.dragBy(-40f)
    assertTrue(book.keepsThePill)

    queue.dragBy(80f)
    assertFalse(book.keepsThePill)
  }

  @Test
  fun aBookFromAPostWithFindsKeepsItsPillBothWays() {
    val back = swipe(waysThroughFindsBackToThePost(swipe(throughFinds = intoFinds)))
    val book = SwipeOff(back, item)
    back.dragBy(-40f)
    assertTrue(book.keepsThePill)

    back.dragBy(80f)
    assertTrue(book.keepsThePill)
  }

  @Test
  fun aBookFromAPostWithNoFindsTakesItsPillAlong() {
    val leavingFinds = swipe(throughFinds = SwipeWays(back = true, forward = false))
    val back = swipe(waysThroughFindsBackToThePost(leavingFinds))
    back.dragBy(-40f)
    assertFalse(SwipeOff(back, item).keepsThePill)
  }
}
