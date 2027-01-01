package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.lazy.grid.LazyGridState
import org.junit.jupiter.api.Tag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@Tag("queue")
class WallClosingTest {
  private val tabs = TabsController()
  private val undo = ClosedTabUndo(tabs)
  private val closing = WallClosing(undo, LazyGridState())

  private fun lineTitle() = closing.onLine(undo.pending.value)?.title

  @Test
  fun endingTheLineKeepsTheUndoForThePill() {
    closing.close(tabs.openSource("a"))
    assertEquals("A", lineTitle())

    closing.endLine()

    assertNull(lineTitle())
    assertEquals("A", undo.pending.value?.closed?.title)
  }

  @Test
  fun aCloseAfterTheLineEndedGetsItsOwnLine() {
    val later = tabs.openSource("b")
    closing.close(tabs.openSource("a"))
    closing.endLine()

    closing.close(later)

    assertEquals("B", lineTitle())
  }
}
