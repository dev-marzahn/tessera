package dev.marzahn.sankaku.tabs

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("queue")
class ClosedBlockPageTest {
  private val tabs = TabsController()

  private fun post(id: String) = Route.Post(id, md5 = null, originTags = emptyList(), label = id, rating = "s")

  init {
    tabs.open(Route.Grid(listOf("a")), background = false)
    tabs.openInBlock(listOf(post("p1")))
    tabs.openInBlock(listOf(post("p2")))
    tabs.open(Route.Grid(listOf("b")), background = false)
  }

  private fun titles() = tabs.tabs.value.map { it.title }

  private fun ComposeUiTest.show() {
    val privacy = PrivacySettings(InMemoryTextFile())
    val seen = SeenStore(InMemoryTextFile())
    setContent {
      SankakuTheme {
        PhoneQueuePage(
          onDismiss = {}, controller = tabs, posts = TabPosts.None, privacy = privacy,
          seen = seen, interacted = { true }, onInteract = {},
          folding = false,
        )
      }
    }
    waitForIdle()
  }

  private fun ComposeUiTest.closedRow(text: String) = onNode(hasText(text) and isHeading())

  private fun ComposeUiTest.actions(text: String) =
    onNodeWithText(text).fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty()

  @Test
  fun theClosedSourcesRowNamesItAndCountsTheKeptPosts() = runComposeUiTest {
    tabs.close(tabs.tabs.value.single { it.title == "A" }.id)
    show()

    closedRow("from A (closed)").assertExists()
    onNodeWithText("2 kept posts stay").assertExists()
    onNodeWithText("p1").assertExists()
  }

  @Test
  fun theRowIsAHeading() = runComposeUiTest {
    tabs.close(tabs.tabs.value.single { it.title == "A" }.id)
    show()

    val config = closedRow("from A (closed)").fetchSemanticsNode().config
    assertTrue(config.contains(SemanticsProperties.Heading))
  }

  @Test
  fun neitherTheClosedRowNorItsPostsOfferAMove() = runComposeUiTest {
    tabs.close(tabs.tabs.value.single { it.title == "A" }.id)
    show()

    val closedActions =
      closedRow("from A (closed)").fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty()
    assertEquals(emptyList(), closedActions.map { it.label })
    assertEquals(listOf("Close"), actions("p1").map { it.label })
  }

  @Test
  fun aTapOnAPostOfTheClosedBlockBringsTheClosedBlockToTheStart() = runComposeUiTest {
    tabs.close(tabs.tabs.value.single { it.title == "A" }.id)
    show()

    onNodeWithText("p2").performClick()
    waitForIdle()

    assertEquals(listOf("p1", "p2", "Browse", "B"), titles())
    assertEquals("p2", tabs.activeTab.title)
    assertNotNull(tabs.tabs.value.single { it.title == "p1" }.closedSource)
  }

  @Test
  fun closingASourceSaysHowManyKeptPostsStayAndUndoIsThere() = runComposeUiTest {
    show()

    assertTrue(actions("A").any { it.label == "Close A · 2 kept stay" })
    assertTrue(actions("A").first { it.label == "Close A · 2 kept stay" }.action())
    waitForIdle()

    onNodeWithText("Closed “A”").assertExists()
    onNodeWithText("2 kept stay").assertExists()
    assertEquals(
      "Closed “A” · 2 kept stay. Undo available",
      onNodeWithText("Closed “A”")
        .fetchSemanticsNode()
        .config
        .getOrNull(SemanticsProperties.ContentDescription)
        ?.single(),
    )
    closedRow("from A (closed)").assertExists()

    onNodeWithText("Undo").performClick()
    waitForIdle()
    assertEquals(listOf("Browse", "A", "p1", "p2", "B"), titles())
    assertNull(tabs.tabs.value.single { it.title == "p1" }.closedSource)
  }
}
