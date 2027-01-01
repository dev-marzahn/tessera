package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import kotlin.test.Test
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("queue")
class ClosePeekTest {
  private val tabs = TabsController(moveRules = MoveRules.Path)
  private val blockOffer = BlockOffer()

  private fun post(id: String) = Route.Post(id, "m$id", listOf("artist_x"), label = "Post $id", rating = "s")

  private fun keptAB(cat: Boolean = true) {
    tabs.open(Route.Grid(listOf("artist_x")), background = false)
    listOf("A", "B").forEach { tabs.openInBlock(listOf(post(it))) }
    if (cat) tabs.open(Route.Grid(listOf("cat")), background = true)
  }

  private fun show(title: String) = tabs.activate(tabs.tabs.value.single { it.title == title }.id)

  private fun peekOver(assertions: ComposeUiTest.() -> Unit) = runComposeUiTest {
    setContent {
      val activeId by tabs.active.collectAsState()
      val tabList by tabs.tabs.collectAsState()
      val active = tabList.first { it.id == activeId }
      Box(Modifier.size(400.dp)) {
        QueueSwipeHost(
          active,
          tabs = tabs,
          upNext = noUpNext(tabs),
          undo = ClosedTabUndo(tabs),
          preload = { _, _ -> emptyMap() },
          content = {
            LocalQueueClosePeek.current?.let { peek ->
              peek.behind()
              peek.Line()
            }
          },
          blockOffer = blockOffer,
        )
      }
    }
    assertions()
  }

  private fun ComposeUiTest.assertShown(vararg texts: String) =
    texts.forEach { onNodeWithText(it, useUnmergedTree = true).assertExists() }

  private fun ComposeUiTest.assertNowhere(vararg texts: String) =
    texts.forEach { onNodeWithText(it, substring = true, useUnmergedTree = true).assertDoesNotExist() }

  @Test
  fun onABlocksLastPostTheLineOverThePillSaysTheClose() {
    keptAB()
    show("Post B")
    peekOver {
      assertShown("Source")
      assertNowhere("Next: ", "Cat")
    }
  }

  @Test
  fun withinTheBlockTheLineOverTheCardSaysTheClose() {
    keptAB()
    show("Post A")
    peekOver { assertShown("Next: Post B", "Kept post") }
  }

  @Test
  fun withDoneWithInTheLinesPlaceTheLineOverTheCardSaysTheClose() {
    keptAB()
    show("Post B")
    blockOffer.show(LeavingBlock.Done(TabId("left"), "Landscape", seen = 0))
    peekOver { assertShown("Next: Cat", "Source") }
  }

  @Test
  fun withAFindNextThePillSaysTheClose() {
    keptAB()
    show("Post B")
    TabsNavigator(tabs).openInNewTab(post("found"))
    peekOver { assertNowhere("Next: ") }
  }

  @Test
  fun onTheLastItemTheLineOverThePillSaysTheEnd() {
    keptAB(cat = false)
    show("Post B")
    peekOver { assertNowhere(END_PANE) }
  }
}
