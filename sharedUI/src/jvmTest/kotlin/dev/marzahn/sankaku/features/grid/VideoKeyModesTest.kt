package dev.marzahn.sankaku.features.grid

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import dev.marzahn.sankaku.ActiveTab
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.features.post.LocalVideoPlayback
import dev.marzahn.sankaku.features.post.FakeVideoPlayback
import dev.marzahn.sankaku.features.post.Seek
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
import org.junit.jupiter.api.Tag
import org.koin.core.context.GlobalContext
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import dev.marzahn.sankaku.testing.OFF_THREAD_WAIT_TIMEOUT_MS
import dev.marzahn.sankaku.testing.awaitUntil

@OptIn(ExperimentalTestApi::class, DelicateCoilApi::class)
@Tag("heavy")
@Tag("viewer")
class VideoKeyModesTest {
  private val types = mapOf(4 to "video/mp4")

  private fun url(path: String) =
    "https://v.sankakucomplex.com/data/$path?e=${(Clock.System.now() + 1.hours).epochSeconds}"

  private fun page(): String {
    val posts = (1..6).joinToString(",") { n ->
      val type = types[n] ?: "image/png"
      val ext = type.substringAfter('/')
      """{"id":"fixture-$n","md5":"fixture-md5-$n","rating":"s","status":"active","file_type":"$type",""" +
        """"width":300,"height":400,"preview_width":300,"preview_height":400,""" +
        """"preview_url":"${url("preview/fixture-$n.png")}",""" +
        """"sample_url":"${url("sample/fixture-$n.$ext")}",""" +
        """"tags":[{"name":"Fixture $n","tagName":"fixture_$n","type":0}],"tag_names":["fixture_$n"]}"""
    }
    return """{"meta":{"next":null,"prev":null},"data":[$posts]}"""
  }

  private val player = FakeVideoPlayback(position = 0.5f)
  private val grid = Route.Grid(listOf("fixture_tag"))

  private val fixture = TestKoin {
    MockEngine { request ->
      if (request.url.host == "sankakuapi.com" && request.url.encodedPath == "/v2/posts/keyset") {
        respond(page(), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
      } else {
        respondError(HttpStatusCode.NotFound)
      }
    }
  }

  @BeforeTest
  fun startFixtureKoin() {
    fixture.start()
    SingletonImageLoader.setUnsafe(fixture.get<ImageLoader>())
  }

  @AfterTest
  fun stop() {
    SingletonImageLoader.reset()
    fixture.stop()
  }

  private fun ComposeUiTest.showVideo() {
    val tabs = GlobalContext.get().get<TabsController>()
    tabs.open(grid, background = false)
    tabs.tabs.value.filter { it.top != grid }.forEach { tabs.close(it.id) }
    val navigator = TabsNavigator(tabs)
    setContent {
      SankakuTheme {
        CompositionLocalProvider(LocalVideoPlayback provides { player }) {
          val activeId by tabs.active.collectAsState()
          val active = tabs.tabs.collectAsState().value.first { it.id == activeId }
          ActiveTab(active, tabs, navigator, rememberSaveableStateHolder()) { key ->
            NavEntry<NavKey>(key) { if (key is Route.Grid) GridScreen(key) }
          }
        }
      }
    }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) {
      onAllNodesWithContentDescription("Fixture 1", substring = true).fetchSemanticsNodes().isNotEmpty()
    }
    waitForIdle()
    repeat(12) {
      if (cursorPost() == 4) return@repeat
      press(Key.D)
    }
    press(Key.Spacebar)
    assertEquals(4, viewerPost())
    awaitUntil { player.isPlaying }
  }

  @OptIn(InternalComposeUiApi::class)
  private fun ComposeUiTest.press(key: Key) {
    val scene = (this as SkikoComposeUiTest).scene
    runOnIdle { scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown)) }
    runOnIdle { scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp)) }
    waitForIdle()
  }

  private fun ComposeUiTest.cursorPost(): Int? =
    onAllNodesWithContentDescription("Fixture", substring = true)
      .fetchSemanticsNodes()
      .firstOrNull { it.config.getOrNull(SemanticsProperties.Selected) == true }
      ?.config?.get(SemanticsProperties.ContentDescription)?.first()
      ?.let { Regex("Fixture (\\d+)").find(it)?.groupValues?.get(1)?.toInt() }

  private fun ComposeUiTest.viewerPost(): Int =
    (1..6).single { n -> onAllNodesWithText("Fixture $n").fetchSemanticsNodes().isNotEmpty() }

  @Test
  fun scrubbingASeeksAndDSeeksOnFromThere() = runDesktopComposeUiTest(width = 1280, height = 832) {
    showVideo()
    press(Key.V)
    press(Key.D)
    press(Key.D)
    press(Key.A)

    assertEquals(listOf(1f, 1f, 0.5f), player.seeks.map(Seek::to))
    assertEquals(4, viewerPost(), "A/D stepped posts while scrubbing")
  }

  @Test
  fun tEndsScrubbingSoDMovesInTheTagList() = runDesktopComposeUiTest(width = 1280, height = 832) {
    showVideo()
    press(Key.V)
    press(Key.T)
    press(Key.D)

    assertTrue(player.seeks.isEmpty(), "D seeked from the tag list")
    assertEquals(4, viewerPost(), "D stepped posts from the tag list instead of moving along the tags")
  }

  @Test
  fun vFromTheTagListTakesTheKeysBackAndScrubs() = runDesktopComposeUiTest(width = 1280, height = 832) {
    showVideo()
    press(Key.T)
    press(Key.V)
    press(Key.A)
    press(Key.Escape)
    press(Key.A)

    assertEquals(listOf(0f), player.seeks.map(Seek::to))
    assertEquals(3, viewerPost())
  }
}
