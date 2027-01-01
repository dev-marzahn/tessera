package dev.marzahn.sankaku.features.post

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.marzahn.sankaku.Navigator
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.api.dto.TagDto
import dev.marzahn.sankaku.data.GridPlace
import dev.marzahn.sankaku.tabs.TabsController
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.ui.Message
import dev.marzahn.sankaku.ui.Messages
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import org.junit.jupiter.api.Tag
import org.koin.compose.koinInject
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import dev.marzahn.sankaku.testing.OFF_THREAD_WAIT_TIMEOUT_MS
import dev.marzahn.sankaku.testing.awaitUntil

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("viewer")
class IncludedTagTapTest {
  private val grid = Route.Grid(listOf("scenery"))
  private val place = GridPlace(post = "fixture-place")
  private val tabs = TabsController().apply {
    open(grid, background = false)
    activeTab.markTouched(grid)
    activeTab.reportPlace(grid, place)
  }
  private val tabCount = tabs.tabs.value.size
  private val shown = mutableListOf<String>()

  private val calls = mutableListOf<String>()
  private lateinit var navigator: Navigator

  private fun recording(tabsNavigator: TabsNavigator) = object : Navigator by tabsNavigator {
    override fun goTo(route: Route) {
      calls += "now $route"
      tabsNavigator.goTo(route)
    }

    override fun openInNewTab(route: Route): Int? {
      calls += "new tab $route"
      return tabsNavigator.openInNewTab(route)
    }
  }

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
  fun startFixtureKoin() {
    fixture.start()
    navigator = recording(TabsNavigator(tabs, fixture.get()))
  }

  @AfterTest
  fun stop() = fixture.stop()

  private fun ComposeUiTest.showPost() {
    setContent {
      SankakuTheme {
        val messages = koinInject<Messages>()
        LaunchedEffect(messages) { messages.messages.collect { message: Message -> shown += message.text } }
        PostDetails(post, searchTags = grid.tags, navigator = navigator, tabs = tabs)
      }
    }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) {
      onAllNodesWithText("Couldn't load recommendations").fetchSemanticsNodes().isNotEmpty()
    }
    waitForIdle()
  }

  private fun assertGridKept() {
    assertEquals(tabCount, tabs.tabs.value.size, "no tab opened")
    assertEquals(listOf(grid), tabs.activeTab.backStack.toList(), "the grid's route and order")
    assertEquals(place, tabs.activeTab.place, "the grid's place")
  }

  @Test
  fun aClickOnAnIncludedChipRunsNoSearchAndSaysSo() = runDesktopComposeUiTest {
    showPost()
    onNodeWithText("Scenery").performClick()
    waitForIdle()

    assertEquals(emptyList(), calls)
    assertGridKept()
    assertEquals(listOf("Already searching Scenery"), shown)
  }

  @Test
  fun aClickOnAPlainChipStillOpensItsPopularSearchNow() = runDesktopComposeUiTest {
    showPost()
    onNodeWithText("Sky").performClick()
    waitForIdle()

    val popular = Route.Grid(listOf("order:popularity", "sky"))
    assertEquals(listOf("now $popular"), calls)
    assertEquals(popular, tabs.activeTab.top)
    assertEquals(emptyList(), shown)
  }

  @Test
  fun aMiddleClickOnAnIncludedChipStillGoesToANewTab() = runDesktopComposeUiTest {
    showPost()
    onNodeWithText("Scenery").performMouseInput {
      moveTo(center)
      press(MouseButton.Tertiary)
      release(MouseButton.Tertiary)
    }
    waitForIdle()

    assertEquals(listOf("new tab ${Route.Grid(listOf("order:popularity", "scenery"))}"), calls)
    assertGridKept()
    assertEquals(emptyList(), shown)
  }

  @Test
  fun theIncludedChipsMenuOffersSearchOnlyThisTagButNotAdd() = runDesktopComposeUiTest {
    showPost()
    onNodeWithText("Scenery").performMouseInput { rightClick() }
    waitForIdle()

    onNodeWithText("Search only this tag").assertExists()
    onNodeWithText("Exclude from search").assertExists()
    onNodeWithText("Remove from search").assertExists()
    onNodeWithText("Add to search").assertDoesNotExist()
    assertEquals(emptyList(), calls)
  }

  @Test
  fun searchOnlyThisTagOnTheGridsOwnTagKeepsTheGridAndSaysSo() = runDesktopComposeUiTest {
    showPost()
    onNodeWithText("Scenery").performMouseInput { rightClick() }
    waitForIdle()
    onNodeWithText("Search only this tag").performClick()
    waitForIdle()

    assertEquals(listOf("now ${Route.Grid(listOf("order:popularity", "scenery"))}"), calls)
    assertGridKept()
    assertEquals(listOf("Already searching Scenery"), shown)
  }
}
