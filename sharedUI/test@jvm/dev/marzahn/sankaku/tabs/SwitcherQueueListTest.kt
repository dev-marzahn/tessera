package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.ui.Messages
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class, DelicateCoilApi::class)
@Tag("heavy")
@Tag("queue")
class SwitcherQueueListTest {
  private val tabs = TabsController()
  private val seen = SeenStore(InMemoryTextFile())
  private var open by mutableStateOf(true)
  private var list by mutableStateOf(false)

  private fun post(id: String) = Route.Post(id, md5 = null, originTags = emptyList(), label = id, rating = "s")

  private fun keep(id: String, from: String) = tabs.openInBlock(listOf(Route.Grid(listOf(from), at = id), post(id)))

  init {
    tabs.open(Route.Grid(listOf("landscape")), background = false)
    keep("l1", "landscape")
    keep("l2", "landscape")
    tabs.open(Route.Grid(listOf("cat")), background = false)
    keep("c1", "cat")
  }

  private fun id(title: String) = tabs.tabs.value.single { it.title == title }.id

  @AfterTest
  fun tearDown() = SingletonImageLoader.reset()

  private fun ComposeUiTest.show() {
    setContent {
      SankakuTheme {
        TabSwitcher(
          open,
          onClose = { open = false },
          list = list,
          onList = { list = it },
          controller = tabs,
          tabPosts = TabPosts.None,
          privacy = PrivacySettings(InMemoryTextFile()),
          seen = seen,
          clearViewed = ClearViewed(tabs, seen, ClearedUndoOnTopLine(ClosedTabUndo(tabs), Messages())),
        )
      }
    }
    waitForIdle()
  }

  private fun ComposeUiTest.press(key: Key, shift: Boolean = false) {
    onNodeWithTag(TAB_SWITCHER_TAG).performKeyInput {
      if (shift) withKeyDown(Key.ShiftLeft) { pressKey(key) } else pressKey(key)
    }
    waitForIdle()
  }

  private fun ComposeUiTest.row(title: String) = onNodeWithTag(queueListRowTag(id(title)), useUnmergedTree = true)

  @Test
  fun qShowsTheQueueListAndBack() = runComposeUiTest {
    show()
    press(Key.Q)
    assertTrue(list)
    onNodeWithTag(QUEUE_LIST_TAG, useUnmergedTree = true).assertExists()
    press(Key.Q)
    assertFalse(list)
  }

  @Test
  fun rowsSayTheirBlockAndWhatsLeft() = runComposeUiTest {
    list = true
    seen.record("l1", null)
    show()
    onNodeWithTag(QUEUE_LIST_COUNT_TAG, useUnmergedTree = true).assertTextContains("6 items · 2 kept left")
    row("Landscape").assert(hasContentDescription("1 of 2 left", substring = true))
    row("l2").assert(hasContentDescription("kept from Landscape", substring = true))
    row("l1").assert(hasContentDescription("kept from Landscape, seen", substring = true))
    row("Cat").assertIsSelected()
  }

  @Test
  fun aLaterPostThatWasSeenIsNotDimmedWhileASeenPostStillIs() = runComposeUiTest {
    list = true
    tabs.tabs.value.single { it.title == "l2" }.markLater()
    seen.record("l1", null)
    seen.record("l2", null)
    show()

    assertEquals(SEEN_ALPHA, row("l1").renderedAlpha())
    assertEquals(1f, row("l2").renderedAlpha())
    onAllNodesWithTag(LATER_MARK_TAG, useUnmergedTree = true).assertCountEquals(1)
    onNode(
      hasTestTag(LATER_MARK_TAG) and hasAnyAncestor(hasTestTag(queueListRowTag(id("l2")))),
      useUnmergedTree = true,
    ).assertExists()
    onNode(
      hasTestTag(LATER_MARK_TAG) and hasAnyAncestor(hasTestTag(queueListRowTag(id("l1")))),
      useUnmergedTree = true,
    ).assertDoesNotExist()
    row("l2").assert(hasContentDescription("Later, kept from Landscape", substring = true))
  }

  @Test
  fun aPostLeftForLaterIsStillLeftAndClearViewedClearsIt() = runComposeUiTest {
    list = true
    seen.record("l1", null)
    tabs.activate(id("l2"))
    tabs.next()
    assertTrue(tabs.tabs.value.single { it.title == "l2" }.later)
    show()
    onNodeWithTag(QUEUE_LIST_COUNT_TAG, useUnmergedTree = true).assertTextContains("6 items · 2 kept left")
    onNodeWithText("Clear viewed · 2").assertExists()
  }

  @Test
  fun wMovesAndSpaceGoes() = runComposeUiTest {
    list = true
    show()
    press(Key.W)
    row("l2").assertIsSelected()
    press(Key.Spacebar)
    assertEquals(id("l2"), tabs.active.value)
    assertFalse(open)
  }

  @Test
  fun xClosesTheItemAndShiftXItsBlock() = runComposeUiTest {
    list = true
    show()
    press(Key.S)
    press(Key.X)
    assertEquals(listOf("Browse", "Landscape", "l1", "l2", "Cat"), tabs.tabs.value.map { it.title })
    row("Cat").assertIsSelected()
    press(Key.W)
    row("l2").assertIsSelected()
    press(Key.X, shift = true)
    assertEquals(listOf("Browse", "Cat"), tabs.tabs.value.map { it.title })
    assertTrue(open)
    press(Key.Z)
    assertEquals(listOf("Browse", "Landscape", "l1", "l2", "Cat"), tabs.tabs.value.map { it.title })
  }

  @Test
  fun rOpensTheBulkCloses() = runComposeUiTest {
    list = true
    show()
    press(Key.R)
    onNodeWithText("Close all but current (5)").assertExists()
  }

  @Test
  fun findListsAKeptItemWithoutItsHeadsProgress() = runComposeUiTest {
    list = true
    show()
    press(Key.Slash)
    onNodeWithTag(QUEUE_LIST_FIND_TAG).performTextInput("l2")
    waitForIdle()
    row("l2").assert(hasContentDescription("left", substring = true).not())
  }

  @Test
  fun slashFindsByTitle() = runComposeUiTest {
    list = true
    show()
    press(Key.Slash)
    onNodeWithTag(QUEUE_LIST_FIND_TAG).performTextInput("l1")
    waitForIdle()
    row("l1").assertExists()
    row("c1").assertDoesNotExist()
  }
}
