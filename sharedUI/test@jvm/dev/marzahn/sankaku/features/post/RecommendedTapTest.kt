package dev.marzahn.sankaku.features.post

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.api.dto.PostDto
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
import kotlinx.serialization.json.Json
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import dev.marzahn.sankaku.testing.OFF_THREAD_WAIT_TIMEOUT_MS
import dev.marzahn.sankaku.testing.awaitUntil
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("viewer")
class RecommendedTapTest {
  private val cat = Route.Grid(listOf("cat"))
  private val kept = Route.Post("p1", "m1", cat.tags, label = "p1")
  private val recommended = PostDto(
    id = "r",
    md5 = "mr",
    rating = "g",
    status = "active",
    fileType = "image/png",
    previewUrl = "https://fixture.invalid/r.png",
  )
  private val tabs = TabsController()
  private lateinit var navigator: TabsNavigator

  private fun item(route: Route) = tabs.tabs.value.single { it.top == route }

  private val fixture = TestKoin {
    val recommendations = Json.encodeToString(listOf(recommended))
    MockEngine { request ->
      if (request.url.parameters["tags"].orEmpty().startsWith("recommended_for_post:p1")) {
        respond(
          recommendations,
          HttpStatusCode.OK,
          headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
        )
      } else {
        respondError(HttpStatusCode.NotFound)
      }
    }
  }

  @BeforeTest
  fun startFixtureKoin() {
    fixture.start()
    navigator = TabsNavigator(tabs, fixture.get())
  }

  @AfterTest
  fun stop() = fixture.stop()

  @Test
  fun aRecommendedPostTappedOnAClosedBlocksKeptPostJoinsThatBlock() = runDesktopComposeUiTest {
    tabs.open(cat, background = false)
    tabs.openInBlock(listOf(Route.Grid(cat.tags, at = "p1"), kept))
    tabs.close(item(cat).id)
    tabs.activate(item(kept).id)
    setContent { SankakuTheme { RecommendedPosts("p1", navigator = navigator, tabs = tabs) } }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) {
      onAllNodesWithContentDescription(SheetStrip.Recommended.label).fetchSemanticsNodes().isNotEmpty()
    }

    onNodeWithContentDescription(SheetStrip.Recommended.label).performClick()
    waitForIdle()

    val opened = tabs.activeTab
    assertEquals("r", (opened.top as Route.Post).id)
    assertEquals(cat.tags, opened.closedSource)
    assertEquals(item(kept).head, opened.head)
  }
}
