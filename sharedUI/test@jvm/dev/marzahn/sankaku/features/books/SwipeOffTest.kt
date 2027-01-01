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
  @Test
  fun aBookKeepsItsPillOnASwipeEitherWay() {
    val item = TabId("item")
    val swipe = QueueSwipeState(TestScope(), snap()) { true }.apply {
      ways = SwipeWays.Both
      width = 400
      start()
    }
    val book = SwipeOff(swipe, item)
    assertFalse(book.keepsThePill)

    swipe.dragBy(-40f)
    assertTrue(book.keepsThePill)

    swipe.dragBy(80f)
    assertTrue(book.keepsThePill)
  }
}
