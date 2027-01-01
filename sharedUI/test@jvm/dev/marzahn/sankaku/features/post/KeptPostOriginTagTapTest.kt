package dev.marzahn.sankaku.features.post

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import dev.marzahn.sankaku.ActiveTab
import dev.marzahn.sankaku.Navigator
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.dto.Meta
import dev.marzahn.sankaku.api.dto.Page
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.api.dto.TagDto
import dev.marzahn.sankaku.data.PostsRepository
import dev.marzahn.sankaku.features.grid.GridCursorRequest
import dev.marzahn.sankaku.features.grid.GridScreen
import dev.marzahn.sankaku.tabs.COUNT_PILL
import dev.marzahn.sankaku.tabs.LocalTabEntry
import dev.marzahn.sankaku.tabs.TabEntry
import dev.marzahn.sankaku.tabs.TabState
import dev.marzahn.sankaku.tabs.TabsController
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.ui.Message
import dev.marzahn.sankaku.ui.Messages
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Tag
import org.koin.compose.koinInject
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import dev.marzahn.sankaku.testing.OFF_THREAD_WAIT_TIMEOUT_MS
import dev.marzahn.sankaku.testing.awaitUntil

private val SOURCE_ROUTE = Route.Grid(listOf("scenery"))

private val SAMPLE_POST = PostDto(
  id = "kept-post-1",
  md5 = "kept-md5-1",
  rating = "s",
  status = "active",
  fileType = "image/png",
  fileWidth = 300,
  fileHeight = 400,
  previewUrl = "https://v.sankakucomplex.com/data/preview/kept-post-1.png",
  sampleUrl = "https://v.sankakucomplex.com/data/sample/kept-post-1.png",
  previewWidth = 300,
  previewHeight = 400,
  tags = listOf(TagDto(name = "Scenery", tagName = "scenery"), TagDto(name = "Sky", tagName = "sky")),
)

private fun TabsController.openTouchedSource(): TabState {
  open(SOURCE_ROUTE, background = false)
  return activeTab.also { it.markTouched(SOURCE_ROUTE) }
}

@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.setContentCollectingMessages(shown: MutableList<String>, content: @Composable () -> Unit) {
  setContent {
    SankakuTheme {
      val messages = koinInject<Messages>()
      LaunchedEffect(messages) { messages.messages.collect { message: Message -> shown += message.text } }
      content()
    }
  }
}

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("viewer")
class KeptPostOriginTagTapTest {
  private val postRoute =
    Route.Post(SAMPLE_POST.id, SAMPLE_POST.md5, SOURCE_ROUTE.tags, label = "Scenery", rating = SAMPLE_POST.rating)
  private val shown = mutableListOf<String>()
  private val fixture = TestKoin()
  private val tabs get() = fixture.get<TabsController>()
  private val navigator get() = fixture.get<Navigator>()

  private val detailsHandle =
    hasContentDescription("Details") and SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription)
  private val sceneryChip = hasText("Scenery") and !hasAnyAncestor(hasTestTag(COUNT_PILL))

  @BeforeTest
  fun startFixtureKoin() {
    fixture.start()
    runBlocking { fixture.get<PostsRepository>().hold(SAMPLE_POST) }
  }

  @AfterTest
  fun stop() = fixture.stop()

  private fun openSourceAndKeepPost(): Pair<TabState, TabState> {
    val source = tabs.openTouchedSource()
    tabs.openInBlock(listOf(postRoute))
    val kept = tabs.tabs.value.single { it.top == postRoute }
    tabs.activate(kept.id)
    return source to kept
  }

  private fun keptPostWithClosedSource(): TabState {
    val (source, kept) = openSourceAndKeepPost()
    tabs.close(source.id)
    tabs.activate(kept.id)
    return kept
  }

  private fun ComposeUiTest.showKeptPost(kept: TabState, touch: Boolean) {
    setContentCollectingMessages(shown) {
      CompositionLocalProvider(LocalTabEntry provides TabEntry(kept, "post")) {
        PostScreen(postRoute, touch = touch)
      }
    }
    waitForIdle()
    if (touch) {
      onNode(detailsHandle).performClick()
      waitForIdle()
      onNode(detailsHandle).performClick()
      waitForIdle()
    }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { onAllNodesWithText("Scenery").fetchSemanticsNodes().isNotEmpty() }
    waitForIdle()
  }

  private fun assertReopenedInFrontWithWayBack(kept: TabState) {
    val reopened = tabs.activeTab
    assertEquals(SOURCE_ROUTE, reopened.top, "reopens with the origin's exact route, not re-sorted")
    val order = tabs.tabs.value
    assertEquals(order.indexOf(reopened) + 1, order.indexOf(kept), "reopened in front of its kept post")
    assertEquals(reopened.id, tabs.sourceOf(kept)?.id, "kept post re-attached to reopened source")
    assertEquals(kept.id, tabs.backReturnOf(reopened)?.id, "way back to the kept post")
    assertTrue(shown.none { it.startsWith("Already searching") }, "no Already searching message: $shown")

    navigator.goBack()
    assertEquals(kept.id, tabs.activeTab.id, "Back returns to the kept post")
  }

  private fun assertJumpedToSource(source: TabState, beforeCount: Int) {
    assertEquals(source.id, tabs.activeTab.id, "jumped to open source")
    assertEquals(beforeCount, tabs.tabs.value.size, "no new item opened")
    assertFalse(shown.any { it.startsWith("Already searching") }, "no Already searching message: $shown")
  }

  @Test
  fun desktopLeftClickOnClosedSourcesTagReopensOriginRouteInFrontWithWayBack() = runDesktopComposeUiTest(1280, 860) {
    val kept = keptPostWithClosedSource()
    showKeptPost(kept, touch = false)

    onNodeWithText("Scenery").performClick()
    waitForIdle()

    assertReopenedInFrontWithWayBack(kept)
  }

  @Test
  fun touchTapOnClosedSourcesTagReopensOriginRouteInFrontWithWayBack() = runDesktopComposeUiTest(412, 915) {
    val kept = keptPostWithClosedSource()
    showKeptPost(kept, touch = true)

    onNode(sceneryChip).performTouchInput { click() }
    waitForIdle()

    assertReopenedInFrontWithWayBack(kept)
  }

  @Test
  fun desktopLeftClickOnOpenSourcesTagJumpsToItWithoutOpeningANewItem() = runDesktopComposeUiTest(1280, 860) {
    val (source, kept) = openSourceAndKeepPost()
    val before = tabs.tabs.value.size
    showKeptPost(kept, touch = false)

    onNodeWithContentDescription("in the queue, item", substring = true).assertExists()
    onNodeWithText("Scenery").performClick()
    waitForIdle()

    assertJumpedToSource(source, before)
  }

  @Test
  fun touchTapOnReopenedSourcesTagJumpsToItWithoutOpeningANewItem() = runDesktopComposeUiTest(412, 915) {
    val kept = keptPostWithClosedSource()
    tabs.search(SOURCE_ROUTE)
    val reopened = tabs.activeTab
    tabs.activate(kept.id)
    val before = tabs.tabs.value.size
    showKeptPost(kept, touch = true)

    onNodeWithContentDescription("in the queue, item", substring = true).assertExists()
    onNode(sceneryChip).performTouchInput { click() }
    waitForIdle()

    assertJumpedToSource(reopened, before)
  }

  @Test
  fun keptPostTagMenuAddOnSourcesTagReopensOriginRouteAndOmitsRemove() = runDesktopComposeUiTest(1280, 860) {
    val kept = keptPostWithClosedSource()
    showKeptPost(kept, touch = false)

    onNodeWithText("Scenery").performMouseInput { rightClick() }
    waitForIdle()

    onNodeWithText("Add to search").assertExists()
    onNodeWithText("Exclude from search").assertExists()
    onNodeWithText("Remove from search").assertDoesNotExist()

    onNodeWithText("Add to search").performClick()
    waitForIdle()

    assertReopenedInFrontWithWayBack(kept)
  }

  @Test
  fun keptPostTagMenuAddOnOtherTagOpensThatTagFromEmptySearch() = runDesktopComposeUiTest(1280, 860) {
    val kept = keptPostWithClosedSource()
    showKeptPost(kept, touch = false)

    onNodeWithText("Sky").performMouseInput { rightClick() }
    waitForIdle()
    onNodeWithText("Add to search").performClick()
    waitForIdle()

    assertEquals(Route.Grid(listOf("sky")), tabs.activeTab.top)
  }

  @Test
  fun keptPostIncludeKeyOnSourcesTagJumpsToOpenSourceWithoutCursorRequest() = runDesktopComposeUiTest(1280, 860) {
    val (source, kept) = openSourceAndKeepPost()
    val before = tabs.tabs.value.size
    val cursorRequest = fixture.get<GridCursorRequest>()
    showKeptPost(kept, touch = false)

    onNode(isFocused()).performKeyInput { pressKey(Key.T) }
    waitForIdle()
    onNode(isFocused()).performKeyInput { pressKey(Key.E) }
    waitForIdle()

    assertJumpedToSource(source, before)
    assertFalse(cursorRequest.take(SOURCE_ROUTE.tags), "no stale cursor request when routing through origin")
  }
}

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("viewer")
class GridViewerIncludedTagTapTest {
  private val shown = mutableListOf<String>()
  private val fixture = TestKoin(engine = {
    val pageJson = Json.encodeToString(Page(listOf(SAMPLE_POST), Meta()))
    MockEngine { request ->
      if (request.url.encodedPath.endsWith("/posts/keyset")) {
        respond(
          pageJson,
          HttpStatusCode.OK,
          headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
        )
      } else {
        respondError(HttpStatusCode.NotFound)
      }
    }
  })
  private val tabs get() = fixture.get<TabsController>()
  private val navigator get() = fixture.get<Navigator>()

  @BeforeTest
  fun startFixtureKoin() = fixture.start()

  @AfterTest
  fun stop() = fixture.stop()

  @Test
  fun gridScreenViewerIncludedChipStillSaysAlreadySearchingAndOpensNothing() = runDesktopComposeUiTest(1280, 860) {
    val source = tabs.openTouchedSource()
    val before = tabs.tabs.value.size

    setContentCollectingMessages(shown) {
      ActiveTab(source, tabs, navigator, rememberSaveableStateHolder()) { key ->
        NavEntry<NavKey>(key) { if (key is Route.Grid) GridScreen(key) }
      }
    }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) {
      onAllNodes(hasContentDescription("Scenery", substring = true)).fetchSemanticsNodes().isNotEmpty()
    }
    onNode(hasContentDescription("Scenery", substring = true)).performClick()
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) {
      onAllNodesWithText("Scenery").fetchSemanticsNodes().isNotEmpty()
    }
    waitForIdle()

    onNodeWithText("Scenery").performClick()
    waitForIdle()

    assertEquals(before, tabs.tabs.value.size, "no tab opened")
    assertEquals(source.id, tabs.activeTab.id, "stayed on grid tab")
    assertEquals(listOf("Already searching Scenery"), shown)
  }
}
