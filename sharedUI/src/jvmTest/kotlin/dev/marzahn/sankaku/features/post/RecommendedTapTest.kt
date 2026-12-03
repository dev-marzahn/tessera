package dev.marzahn.sankaku.features.post

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import coil3.ImageLoader
import coil3.PlatformContext
import dev.marzahn.sankaku.ACCESSIBILITY_FILE
import dev.marzahn.sankaku.CACHE_DIR
import dev.marzahn.sankaku.CACHE_FILE
import dev.marzahn.sankaku.DebugFlags
import dev.marzahn.sankaku.FIRST_LAUNCH_FILE
import dev.marzahn.sankaku.GRID_FILE
import dev.marzahn.sankaku.KNOWN_TAGS_FILE
import dev.marzahn.sankaku.OUTBOX_FILE
import dev.marzahn.sankaku.PLAYER_FILE
import dev.marzahn.sankaku.PRIVACY_FILE
import dev.marzahn.sankaku.QUEUE_FILE
import dev.marzahn.sankaku.READING_FILE
import dev.marzahn.sankaku.REOPEN_HINT_FILE
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.SEEN_FILE
import dev.marzahn.sankaku.TIPS_FILE
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.UPDATES_FILE
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.auth.InMemoryTokenStore
import dev.marzahn.sankaku.auth.TokenStorageStatus
import dev.marzahn.sankaku.auth.TokenStore
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.TextFile
import dev.marzahn.sankaku.di.authModule
import dev.marzahn.sankaku.di.booksModule
import dev.marzahn.sankaku.di.gridModule
import dev.marzahn.sankaku.di.postModule
import dev.marzahn.sankaku.di.sharedModule
import dev.marzahn.sankaku.di.shellModule
import dev.marzahn.sankaku.tabs.FileTabStateStore
import dev.marzahn.sankaku.tabs.TabStateStore
import dev.marzahn.sankaku.tabs.TabsController
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.serialization.json.Json
import okio.Path.Companion.toOkioPath
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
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

  @BeforeTest
  fun startFixtureKoin() {
    val cache = Files.createTempDirectory("recommended-tap").toFile()
    val platform = module {
      single<TokenStore> { InMemoryTokenStore() }
      single { TokenStorageStatus.InMemory }
      single { DebugFlags() }
      single(CACHE_DIR) { cache.toOkioPath() }
      listOf(KNOWN_TAGS_FILE, PLAYER_FILE, REOPEN_HINT_FILE, PRIVACY_FILE, ACCESSIBILITY_FILE, QUEUE_FILE, GRID_FILE, CACHE_FILE, TIPS_FILE, SEEN_FILE, UPDATES_FILE, FIRST_LAUNCH_FILE, READING_FILE, OUTBOX_FILE)
        .forEach { name -> single<TextFile>(name) { InMemoryTextFile() } }
      single<TabStateStore> { FileTabStateStore(InMemoryTextFile()) }
      single<SaveFolder> { DirectorySaveFolder(cache, opener = {}) }
      single<PlatformContext> { PlatformContext.INSTANCE }
    }
    val recommendations = Json.encodeToString(listOf(recommended))
    val fixtures = module {
      single<HttpClientEngine> {
        MockEngine { request ->
          if (request.url.parameters["tags"].orEmpty().startsWith("recommended_for_post:p1")) {
            respond(recommendations, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
          } else {
            respondError(HttpStatusCode.NotFound)
          }
        }
      }
      single<ImageLoader> { ImageLoader.Builder(PlatformContext.INSTANCE).build() }
    }
    val koin = startKoin { modules(sharedModule, platform, shellModule, authModule, gridModule, postModule, booksModule, fixtures) }.koin
    navigator = TabsNavigator(tabs, koin.get())
  }

  @AfterTest
  fun stop() = stopKoin()

  @Test
  fun aRecommendedPostTappedOnAClosedBlocksKeptPostJoinsThatBlock() = runDesktopComposeUiTest {
    tabs.open(cat, background = false)
    tabs.openInBlock(listOf(Route.Grid(cat.tags, at = "p1"), kept))
    tabs.close(item(cat).id)
    tabs.activate(item(kept).id)
    setContent { SankakuTheme { RecommendedPosts("p1", navigator = navigator, tabs = tabs) } }
    waitUntil(timeoutMillis = 5_000) { onAllNodesWithContentDescription(SheetStrip.Recommended.label).fetchSemanticsNodes().isNotEmpty() }

    onNodeWithContentDescription(SheetStrip.Recommended.label).performClick()
    waitForIdle()

    val opened = tabs.activeTab
    assertEquals("r", (opened.top as Route.Post).id)
    assertEquals(cat.tags, opened.closedSource)
    assertEquals(item(kept).head, opened.head)
  }
}
