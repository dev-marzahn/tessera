package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.lazy.grid.LazyGridState
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.queue.SeenStore
import org.junit.jupiter.api.Tag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@Tag("queue")
class WallClosingTest {
  private val tabs = TabsController()
  private val undo = ClosedTabUndo(tabs)
  private var interactions = 0
  private val closing = WallClosing(undo, LazyGridState(), onInteract = { interactions++ })

  private fun lineTitle() = closing.onLine(undo.pending.value)?.closed?.title

  @Test
  fun everyCloseCountsAsTouchingThePage() {
    closing.close(tabs.openSource("a"))
    closing.closeAll(listOf(tabs.openSource("b").id))

    assertEquals(2, interactions)
  }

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

  @Test
  fun aBulkCloseAndClearViewedAnswerOnTheSameLineInFullAndTheirUndoReopensThePosts() {
    val posts = listOf("p1", "p2").onEach { tabs.openInBlock(listOf(keptPost(it))) }
    val clearViewed = ClearViewed(
      tabs,
      SeenStore(InMemoryTextFile()),
      ClearedUndo { undo.opened(it, Closing.Cleared) },
    )
    val kept = { tabs.tabs.value.filter { it.kind.isKept } }
    val closes = mapOf(
      "Closed 2 items. Undo available" to { closing.closeAll(kept().map { it.id }) },
      "Cleared 2 kept posts. Undo available" to { closing.clear(clearViewed) },
    )
    kept().forEach { it.markLater() }

    for ((spoken, close) in closes) {
      close()
      assertEquals(emptyList(), kept())
      val line = checkNotNull(closing.onLine(undo.pending.value))
      assertEquals(spoken, line.closing.words(line.closed).spokenWithUndo)

      closing.undo(line)
      assertEquals(posts.size, kept().size)
      assertNull(lineTitle())
    }
  }
}
