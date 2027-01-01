package dev.marzahn.sankaku.tabs

import org.junit.jupiter.api.Tag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

@Tag("queue")
class WallScrollTest {
  private val scroll = WallScroll(firstItem = 1100)
  private val opened = scroll.grid

  private fun place() = scroll.grid.firstVisibleItemIndex to scroll.grid.firstVisibleItemScrollOffset

  @Test
  fun aJumpFarUpTakesAFreshGridSoThatTheLinesPassedAreNotComposed() {
    scroll.jumpTo(item = 300, offset = 20)

    assertNotSame(opened, scroll.grid)
    assertEquals(300 to 20, place())
  }

  @Test
  fun aJumpDownKeepsTheGrid() {
    scroll.jumpTo(item = 2100, offset = 20)

    assertSame(opened, scroll.grid)
    assertEquals(2100 to 20, place())
  }

  @Test
  fun aJumpUpOfAScreenOrLessIsNotMoreThanAScreenAbove() {
    for (item in listOf(1099, 1064)) {
      assertFalse(isMoreThanAScreenAbove(item, firstVisibleItem = 1100, visibleItems = 36), "$item")
    }
  }

  @Test
  fun aJumpUpPastAScreenIsMoreThanAScreenAbove() {
    assertTrue(isMoreThanAScreenAbove(item = 1063, firstVisibleItem = 1100, visibleItems = 36))
  }
}
