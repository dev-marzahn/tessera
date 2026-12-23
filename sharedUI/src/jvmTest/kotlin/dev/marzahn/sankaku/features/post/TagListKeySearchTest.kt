package dev.marzahn.sankaku.features.post

import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.marzahn.sankaku.Navigator
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.api.dto.TagDto
import dev.marzahn.sankaku.data.SearchTags
import dev.marzahn.sankaku.features.grid.GridCursorRequest
import dev.marzahn.sankaku.tabs.TabsController
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import dev.marzahn.sankaku.testing.OFF_THREAD_WAIT_TIMEOUT_MS
import dev.marzahn.sankaku.testing.awaitUntil
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("viewer")
class TagListKeySearchTest {
  private val tabs = TabsController()
  private val calls = mutableListOf<String>()
  private val navigator = object : Navigator {
    override fun goTo(route: Route) {
      calls += "now $route"
    }

    override fun goBack() = Unit

    override fun replaceTop(route: Route) = Unit

    override fun openInNewTab(route: Route): Int? = null.also { calls += "new tab $route" }
  }

  private val post = PostDto(
    id = "fixture-post",
    md5 = "fixture-md5",
    rating = "s",
    status = "active",
    fileType = "image/png",
    tags = listOf(TagDto(name = "Sky", tagName = "sky")),
  )

  private val fixture = TestKoin()
  private val cursorRequest get() = fixture.get<GridCursorRequest>()

  @BeforeTest
  fun startFixtureKoin() = fixture.start()

  @AfterTest
  fun stop() = fixture.stop()

  private fun ComposeUiTest.showTagList(search: List<String>) {
    lateinit var focus: FocusRequester
    setContent {
      SankakuTheme {
        focus = remember { FocusRequester() }
        PostDetails(post, searchTags = search, tagListFocus = focus, navigator = navigator, tabs = tabs)
      }
    }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) {
      onAllNodesWithText("Couldn't load recommendations").fetchSemanticsNodes().isNotEmpty()
    }
    runOnIdle { focus.requestFocus() }
    waitForIdle()
  }

  private fun ComposeUiTest.press(key: Key, shift: Boolean = false) {
    onNode(isFocused()).performKeyInput {
      if (shift) keyDown(Key.ShiftLeft)
      pressKey(key)
      if (shift) keyUp(Key.ShiftLeft)
    }
    waitForIdle()
  }

  private fun searchesHereWithTheCursor(
    key: Key,
    search: List<String>,
    expected: List<String>,
  ) = runDesktopComposeUiTest {
    showTagList(search)
    press(key)

    assertEquals(listOf("now ${Route.Grid(expected)}"), calls)
    assertFalse(cursorRequest.take(search), "another grid (the one under the viewer, another tab) doesn't get it")
    assertTrue(cursorRequest.take(expected), "the grid it opens starts with its cursor")
    assertFalse(cursorRequest.take(expected), "only that grid gets it")
  }

  @Test
  fun eIncludesHereAndTheNewGridHasTheCursor() =
    searchesHereWithTheCursor(Key.E, listOf("scenery"), searchAfterKey(listOf("scenery"), "sky", TagKey.Include)!!)

  @Test
  fun qExcludesHereAndTheNewGridHasTheCursor() =
    searchesHereWithTheCursor(Key.Q, listOf("scenery"), searchAfterKey(listOf("scenery"), "sky", TagKey.Exclude)!!)

  @Test
  fun spaceSearchesOnlyThisTagHereAndTheNewGridHasTheCursor() =
    searchesHereWithTheCursor(Key.Spacebar, listOf("scenery"), SearchTags.searchForOpenedTag("sky"))

  @Test
  fun backspaceRemovesHereAndTheNewGridHasTheCursor() =
    searchesHereWithTheCursor(Key.Backspace, listOf("scenery", "sky"), listOf("scenery"))

  @Test
  fun withShiftTheSearchGoesToABackgroundTabWithoutTheCursor() = runDesktopComposeUiTest {
    showTagList(listOf("scenery"))
    press(Key.E, shift = true)

    val included = searchAfterKey(listOf("scenery"), "sky", TagKey.Include)!!
    assertEquals(listOf("new tab ${Route.Grid(included)}"), calls)
    assertFalse(cursorRequest.take(included), "a background tab's grid starts without the cursor")
  }
}
