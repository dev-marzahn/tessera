package dev.marzahn.sankaku.features.post

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.api.dto.TagDto
import dev.marzahn.sankaku.tabs.TabsController
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.ui.Message
import dev.marzahn.sankaku.ui.Messages
import dev.marzahn.sankaku.ui.components.LATER
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import org.junit.jupiter.api.Tag
import org.koin.compose.koinInject
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import dev.marzahn.sankaku.testing.OFF_THREAD_WAIT_TIMEOUT_MS
import dev.marzahn.sankaku.testing.awaitUntil

@OptIn(ExperimentalTestApi::class)
@Tag("viewer")
class OpenTagForLaterTest {
  private val grid = Route.Grid(listOf("scenery"))
  private val sky = Route.Grid(listOf("order:popularity", "sky"))
  private val tabs = TabsController().apply {
    open(grid, background = false)
    activeTab.markTouched(grid)
  }
  private val gridTab = tabs.activeTab
  private val shown = mutableListOf<Message>()

  private val post = PostDto(
    id = "fixture-post",
    md5 = "fixture-md5",
    rating = "s",
    status = "active",
    fileType = "image/png",
    tags = listOf(TagDto(name = "Scenery", tagName = "scenery"), TagDto(name = "Sky", tagName = "sky")),
  )

  private val fixture = TestKoin()

  @BeforeTest
  fun startFixtureKoin() = fixture.start()

  @AfterTest
  fun stop() = fixture.stop()

  private fun ComposeUiTest.showPost(touch: Boolean = true) {
    setContent {
      SankakuTheme {
        val messages = koinInject<Messages>()
        LaunchedEffect(messages) { messages.messages.collect { shown += it } }
        PostDetails(post, searchTags = grid.tags, navigator = TabsNavigator(tabs, messages), tabs = tabs, touch = touch)
      }
    }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) {
      onAllNodesWithText("Couldn't load recommendations").fetchSemanticsNodes().isNotEmpty()
    }
    waitForIdle()
  }

  @Test
  @Tag("heavy")
  fun oneTapOnTheClockOpensTheTagForLaterAndSaysWhereItWent() = runDesktopComposeUiTest {
    showPost()
    val before = tabs.tabs.value.size
    onNodeWithContentDescription("Open Sky for later").performClick()
    waitForIdle()

    assertEquals(before + 1, tabs.tabs.value.size, "one item added")
    assertEquals(gridTab.id, tabs.activeTab.id, "the post stays shown")
    val opened = tabs.tabs.value.single { it.top == sky }
    assertEquals(grid.tags, opened.foundOn?.search, "found on the grid")
    val line = shown.single()
    val position = tabs.tabs.value.size
    assertEquals("Sky · later, item $position · from Scenery", line.text)
    assertEquals(OPEN_NOW, line.actionLabel)
    onNodeWithContentDescription("Go to Sky, item $position").assertExists()

    line.onAction()
    assertEquals(opened.id, tabs.activeTab.id, "Open now shows it")
    assertEquals(before + 1, tabs.tabs.value.size, "and adds nothing")
  }

  @Test
  @Tag("heavy")
  fun aTapOnTheNameStillOpensItNow() = runDesktopComposeUiTest {
    showPost()
    onNodeWithText("Sky").performTouchInput { click(percentOffset(0.15f, 0.5f)) }
    waitForIdle()

    assertEquals(sky, tabs.activeTab.top)
    assertTrue(shown.isEmpty(), "no line")
  }

  @Test
  @Tag("heavy")
  fun aHoldGivesTheSheetWithItsRowsLaterSpeltOut() = runDesktopComposeUiTest {
    showPost()
    onNodeWithText("Sky").performTouchInput { longClick(percentOffset(0.15f, 0.5f)) }
    waitForIdle()

    assertTrue(onAllNodesWithText(LATER).fetchSemanticsNodes().size >= 2, "a Later on each search row")
    onNodeWithContentDescription(forLaterLabel("Search only this tag")).performClick()
    waitForIdle()
    assertEquals(gridTab.id, tabs.activeTab.id)
    assertTrue(tabs.tabs.value.any { it.top == sky }, "opened for later")
  }

  @Test
  @Tag("heavy")
  fun aTagAlreadyInTheQueueShowsItsMarkAndATapGoesThere() = runDesktopComposeUiTest {
    tabs.open(sky, background = true)
    val queued = tabs.tabs.value.single { it.top == sky }
    showPost()

    onNodeWithContentDescription("Open Sky for later").assertDoesNotExist()
    onNodeWithContentDescription("Go to Sky, item ${tabs.tabs.value.size}").performClick()
    waitForIdle()
    assertEquals(queued.id, tabs.activeTab.id)
  }

  @Test
  @Tag("heavy")
  fun anIncludedTagWhoseSearchIsQueuedHasNoSegment() = runDesktopComposeUiTest {
    showPost()
    onNodeWithContentDescription("Open Scenery for later").assertDoesNotExist()
    onNodeWithContentDescription("Go to Scenery", substring = true).assertDoesNotExist()
  }

  @Test
  @Tag("heavy")
  fun desktopHasNoClock() = runDesktopComposeUiTest {
    showPost(touch = false)
    onNodeWithContentDescription("Open Sky for later").assertDoesNotExist()
  }

  @Test
  fun theLineLeavesOutAnOriginItHasNot() {
    assertEquals("Pink flower · later, item 31 · from Scenery", openedForLaterText("Pink flower", 31, "Scenery"))
    assertEquals("Pink flower · later, item 31", openedForLaterText("Pink flower", 31, null))
  }
}
