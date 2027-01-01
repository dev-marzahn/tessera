package dev.marzahn.sankaku.features.post

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.marzahn.sankaku.Navigator
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.data.PostStateStore
import dev.marzahn.sankaku.tabs.TabsController
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.util.Collections
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import dev.marzahn.sankaku.testing.OFF_THREAD_WAIT_TIMEOUT_MS
import dev.marzahn.sankaku.testing.awaitUntil
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("viewer")
class SheetStripsTest {
  private val tabs = TabsController().apply { open(Route.Grid(listOf("scenery")), background = false) }
  private val calls = mutableListOf<String>()
  private val tabsNavigator = TabsNavigator(tabs)
  private val navigator = object : Navigator by tabsNavigator {
    override fun goTo(route: Route) {
      calls += "now $route"
      tabsNavigator.goTo(route)
    }

    override fun openInNewTab(route: Route): Int? {
      calls += "new tab $route"
      return tabsNavigator.openInNewTab(route)
    }
  }

  private val asked: MutableList<String> = Collections.synchronizedList(mutableListOf())
  private var childCount = 2

  private val post =
    PostDto(id = POST, md5 = "fixture-md5", rating = "s", status = "active", parentId = PARENT, hasChildren = true)

  private val fixture = TestKoin {
    MockEngine { request ->
      val path = request.url.encodedPath
      val tags = request.url.parameters["tags"].orEmpty()
      if (path.startsWith("/posts/")) return@MockEngine respondError(HttpStatusCode.NotFound)
      asked += "$path $tags"
      val body = when {
        path == "/v2/posts" -> "[${postJson(RECOMMENDED, favourited = true)}]"
        tags.startsWith("id:$PARENT") -> page(postJson(PARENT, favourited = true))
        tags.startsWith("parent:$POST") ->
          page(*(1..childCount).map { postJson("$CHILD$it", favourited = false, parent = POST) }.toTypedArray())
        else -> page()
      }
      respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
    }
  }

  @BeforeTest
  fun startFixtureKoin() = fixture.start()

  @AfterTest
  fun stop() = fixture.stop()

  private val store get() = fixture.get<PostStateStore>()

  private fun ComposeUiTest.showPost(shown: PostDto = post) {
    setContent { SankakuTheme { PostDetails(shown, navigator = navigator, tabs = tabs) } }
    awaitStrips()
  }

  private fun ComposeUiTest.awaitStrips() {
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { onAllNodesWithText("Recommended").fetchSemanticsNodes().isNotEmpty() }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) {
      onAllNodesWithContentDescription("Recommended post", substring = true).fetchSemanticsNodes().isNotEmpty()
    }
    waitForIdle()
  }

  private fun ComposeUiTest.awaitLabel(label: String) =
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) {
      onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()
    }

  @Test
  fun aPostWithAParentAndChildrenShowsThemAsThumbnailsInOneRequestEach() = runDesktopComposeUiTest {
    showPost()
    awaitLabel("Parent post, favourited")
    awaitLabel("Child post")

    onNodeWithText("Parent").assertExists()
    onNodeWithText("Children").assertExists()
    assertEquals(2, onAllNodesWithContentDescription("Child post").fetchSemanticsNodes().size)
    assertEquals(
      listOf(
        "/v2/posts recommended_for_post:$POST rating:s",
        "/v2/posts/keyset id:$PARENT rating:s",
        "/v2/posts/keyset parent:$POST rating:s",
      ),
      asked.sorted(),
      "one request per strip, none per thumbnail",
    )
  }

  @Test
  fun aPostWithNeitherShowsNoParentOrChildrenAndAsksNothingForThem() = runDesktopComposeUiTest {
    showPost(post.copy(parentId = null, hasChildren = false))

    assertTrue(onAllNodesWithText("Parent").fetchSemanticsNodes().isEmpty())
    assertTrue(onAllNodesWithText("Children").fetchSemanticsNodes().isEmpty())
    assertEquals(listOf("/v2/posts recommended_for_post:$POST rating:s"), asked.toList())
  }

  @Test
  fun theStripsAskNothingWhileTheDetailsAreClosedAndOnceEachWhenOpened() = runDesktopComposeUiTest {
    var open by mutableStateOf(false)
    setContent {
      SankakuTheme {
        Box(if (open) Modifier else Modifier.height(0.dp)) { PostDetails(post, navigator = navigator, tabs = tabs) }
      }
    }
    mainClock.advanceTimeBy(300)
    waitForIdle()
    assertEquals(emptyList(), asked.toList(), "nothing asked while closed")

    open = true
    awaitStrips()
    awaitLabel("Parent post, favourited")
    awaitLabel("Child post")
    open = false
    waitForIdle()
    open = true
    waitForIdle()
    assertEquals(3, asked.size, "the parent, the children and the recommendations, once each: $asked")
  }

  @Test
  fun everyStripsHeartFollowsTheSharedFavouriteState() = runDesktopComposeUiTest {
    showPost()
    awaitLabel("Parent post, favourited")
    awaitLabel("Child post")
    awaitLabel("Recommended post, favourited")
    assertEquals(
      2,
      onAllNodesWithContentDescription("Child post").fetchSemanticsNodes().size,
      "not favourited, no heart",
    )

    store.beginToggle("${CHILD}1", true, 1)
    store.beginToggle(PARENT, false, 0)
    store.beginToggle(RECOMMENDED, false, 0)
    waitForIdle()

    onNodeWithContentDescription("Child post, favourited").assertExists()
    assertEquals(1, onAllNodesWithContentDescription("Child post").fetchSemanticsNodes().size)
    onNodeWithContentDescription("Parent post").assertExists()
    onNodeWithContentDescription("Recommended post").assertExists()
    assertTrue(onAllNodesWithContentDescription("favourited", substring = true).fetchSemanticsNodes().size == 1)
  }

  @Test
  fun aClickOpensTheParentHereAndAMiddleClickInABackgroundTabOnce() = runDesktopComposeUiTest {
    showPost()
    awaitLabel("Parent post, favourited")
    val parent = Route.Post(PARENT, MD5, emptyList(), null, "s")

    onNodeWithContentDescription("Parent post, favourited").performScrollTo().performMouseInput { middleClick() }
    waitForIdle()
    assertEquals(listOf("new tab $parent"), calls)
    val tabCount = tabs.tabs.value.size

    onNodeWithText("In tab", useUnmergedTree = true).assertExists()
    onNodeWithContentDescription("Parent post, favourited").performMouseInput { middleClick() }
    waitForIdle()
    assertEquals(tabCount, tabs.tabs.value.size, "no second tab")
    onNodeWithText("Already tab", substring = true, useUnmergedTree = true).assertExists()

    calls.clear()
    onNodeWithContentDescription("Parent post, favourited").performClick()
    waitForIdle()
    assertEquals(listOf("now $parent"), calls)
  }

  @Test
  fun aClickOpensAChildHereAndAFullStripEndsInATileOpeningThemAll() = runDesktopComposeUiTest {
    childCount = 20
    showPost()
    awaitLabel("Child post")

    onAllNodesWithContentDescription("Child post")[0].performScrollTo().performClick()
    waitForIdle()
    assertEquals(listOf("now ${Route.Post("${CHILD}1", MD5, emptyList(), null, "s")}"), calls)

    calls.clear()
    onNode(hasScrollToKeyAction() and hasAnyDescendant(hasContentDescription("Child post"))).performScrollToKey("more")
    onNodeWithText("All").performClick()
    waitForIdle()
    assertEquals(listOf("now ${Route.Grid(listOf("parent:$POST"))}"), calls)
  }

  private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertExists() = assertExists()

  private fun androidx.compose.ui.test.MouseInjectionScope.middleClick() {
    moveTo(center)
    press(MouseButton.Tertiary)
    release(MouseButton.Tertiary)
  }

  private companion object {
    const val POST = "fixture-post"
    const val PARENT = "fixture-parent"
    const val CHILD = "fixture-child-"
    const val RECOMMENDED = "fixture-recommended"
    const val MD5 = "0123456789abcdef0123456789abcdef"

    fun postJson(id: String, favourited: Boolean, parent: String? = null) = """
      { "id": "$id", "md5": "$MD5", "rating": "s", "status": "active",
        "preview_url": "https://fixture.invalid/preview.jpg", "file_url": "https://fixture.invalid/file.png",
        "file_type": "image/png", "is_favorited": $favourited${parent?.let { """, "parent_id": "$it"""" }.orEmpty()} }
    """.trimIndent()

    fun page(vararg posts: String) =
      """{ "meta": { "next": null, "prev": null }, "data": [${posts.joinToString(",")}] }"""
  }
}
