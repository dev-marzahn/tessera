package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.asImage
import coil3.memory.MemoryCache
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.AuthApi
import dev.marzahn.sankaku.api.PostsApi
import dev.marzahn.sankaku.api.RateLimiter
import dev.marzahn.sankaku.api.createAuthClient
import dev.marzahn.sankaku.api.createMainClient
import dev.marzahn.sankaku.auth.AuthSession
import dev.marzahn.sankaku.auth.InMemoryTokenStore
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PostStateStore
import dev.marzahn.sankaku.data.PostsRepository
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.log.RequestLog
import dev.marzahn.sankaku.net.ConnectivityState
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.shell.MenuBadge
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Bitmap
import org.junit.jupiter.api.Tag
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class, DelicateCoilApi::class)
@Tag("heavy")
@Tag("queue")
class QueueWallTest {
  private val tabs = TabsController()
  private val privacy = PrivacySettings(InMemoryTextFile())
  private val seen = SeenStore(InMemoryTextFile())
  private val scope = CoroutineScope(SupervisorJob())
  private val requests = AtomicInteger()
  private val dismissals = AtomicInteger()

  private val previews = run {
    val engine = MockEngine {
      requests.incrementAndGet()
      respondError(HttpStatusCode.InternalServerError)
    }
    val log = RequestLog()
    val limiter = RateLimiter(limits = emptyMap())
    val connectivity = ConnectivityState()
    val session = AuthSession(AuthApi(createAuthClient(engine, log, limiter, connectivity)), InMemoryTokenStore())
    runBlocking { session.restore() }
    val posts = PostsApi(createMainClient(engine, log, limiter, connectivity, session))
    SourcePreviews(PostsRepository(posts, PostStateStore(), session, scope), session, privacy)
  }

  @AfterTest
  fun tearDown() {
    scope.cancel()
    SingletonImageLoader.reset()
  }

  private fun sourceWithPosts(search: String, posts: Int) {
    tabs.open(Route.Grid(listOf(search)), background = false)
    repeat(posts) { index ->
      val id = "$search-$index"
      val post = Route.Post(id, md5 = null, originTags = emptyList(), label = id, rating = "s")
      tabs.openInBlock(listOf(Route.Grid(listOf(search), at = id), post))
    }
  }

  private fun tab(title: String) = tabs.tabs.value.single { it.title == title }

  private fun sourceWithAPictureOfEachRating() {
    val loader = ImageLoader.Builder(PlatformContext.INSTANCE)
      .memoryCache { MemoryCache.Builder().maxSizeBytes(1024 * 1024).build() }
      .build()
    tabs.open(Route.Grid(listOf("scenery")), background = false)
    for (rating in listOf("s", "q")) {
      val post = keptPost(rating, rating)
      val picture = Bitmap().apply { allocN32Pixels(8, 8) }.asImage()
      loader.memoryCache!![MemoryCache.Key("${post.md5}-Preview")] = MemoryCache.Value(picture)
      tabs.openInBlock(listOf(Route.Grid(listOf("scenery"), at = rating), post))
    }
    SingletonImageLoader.setUnsafe(loader)
  }

  private fun ComposeUiTest.blurred() =
    onAllNodesWithTag(BLURRED_TAG, useUnmergedTree = true).fetchSemanticsNodes().size

  private fun onPhone(
    fontScale: Float = 1f,
    interacted: Boolean = true,
    controller: TabsController = tabs,
    test: ComposeUiTest.() -> Unit,
  ) =
    runDesktopComposeUiTest(width = 427, height = 900) {
      setContent {
        SankakuTheme {
          CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
            QueueWall(
              leaving = false,
              onDismiss = { dismissals.incrementAndGet() },
              interacted = interacted,
              onInteract = {},
              onListTop = {},
              onMenu = {},
              menuBadge = MenuBadge.None,
              controller = controller,
              privacy = privacy,
              posts = TabPosts.None,
              previews = previews,
              seen = seen,
            )
          }
        }
      }
      waitForIdle()
      test()
    }

  private fun ComposeUiTest.divider(title: String) = onNode(isHeading() and hasText(title))

  private fun ComposeUiTest.topOf(description: String) =
    onNodeWithContentDescription(description, substring = true).getBoundsInRoot().top

  @Test
  fun openingAndScrollingAsksForNothing() {
    sourceWithPosts("artist_x", posts = 40)
    sourceWithPosts("feed:following", posts = 1)
    sourceWithPosts("artist_y", posts = 0)
    tabs.activate(tabs.tabs.value.first().id)

    onPhone {
      divider("Artist X").assertExists()
      onNodeWithTag(QUEUE_WALL_TAG).performScrollToIndex(40)
      waitForIdle()
      divider("Following").assertExists()
      divider("Artist Y").assertExists()
      assertEquals(0, requests.get())
    }
  }

  @Test
  fun aTapOnATileOrADividerShowsThatItemAndClosesThePage() {
    sourceWithPosts("artist_x", posts = 3)
    tabs.activate(tabs.tabs.value.first().id)

    onPhone {
      onNodeWithContentDescription("artist_x-1", substring = true).performClick()
      assertEquals(tab("artist_x-1").id, tabs.active.value)

      divider("Artist X").performClick()
      assertEquals(tab("Artist X").id, tabs.active.value)
      assertEquals(2, dismissals.get())
    }
  }

  @Test
  fun aTapOnTheNumberOfAFindShowsTheFind() {
    val user = PhoneUser("U1", "S" to listOf("U1", "U2"))
    user.keeps("r1")

    onPhone(controller = user.tabs) {
      onNodeWithContentDescription("found on U1", substring = true).performTouchInput { click(Offset(16f, 14f)) }
      assertEquals("r1", user.shown)
    }
  }

  @Test
  fun aDividerStaysAtTheTopWhileItsPostsScrollUnderIt() {
    sourceWithPosts("artist_x", posts = 80)
    tabs.activate(tabs.tabs.value.first().id)

    onPhone {
      val wall = onNodeWithTag(QUEUE_WALL_TAG)
      wall.performScrollToIndex(40)
      waitForIdle()
      assertEquals(wall.getBoundsInRoot().top, divider("Artist X").getBoundsInRoot().top)
    }
  }

  @Test
  fun aClosedSourcesDividerCannotBeTapped() {
    sourceWithPosts("artist_x", posts = 2)
    tabs.close(tab("Artist X").id)

    onPhone { divider("Artist X (closed)").assertHasNoClickAction() }
  }

  @Test
  fun theWayBackNamesTheCurrentItemAndKeepsIt() {
    sourceWithPosts("artist_x", posts = 3)
    val current = tab("artist_x-2").id
    tabs.activate(current)

    onPhone {
      onNodeWithContentDescription("Back to artist_x-2").performClick()
      assertEquals(1, dismissals.get())
      assertEquals(current, tabs.active.value)
    }
  }

  @Test
  fun onlyTheR15TileIsBlurredUntilTheFirstTouch() {
    sourceWithAPictureOfEachRating()
    tabs.activate(tab("s").id)

    onPhone(interacted = false) { assertEquals(1, blurred()) }
    onPhone(interacted = true) { assertEquals(0, blurred()) }
  }

  @Test
  fun theWayBackToAnR15ItemIsBlurredWithGOnlyOn() {
    sourceWithAPictureOfEachRating()
    tabs.activate(tab("q").id)
    privacy.setGOnly(true)

    onPhone {
      onNodeWithContentDescription("q,", substring = true).assertDoesNotExist()
      assertEquals(1, blurred())
    }
  }

  @Test
  fun fourTilesStandInARow() {
    sourceWithPosts("artist_x", posts = 5)
    tabs.activate(tabs.tabs.value.first().id)

    onPhone {
      assertEquals(topOf("artist_x-0"), topOf("artist_x-3"))
      assertEquals(true, topOf("artist_x-4") > topOf("artist_x-3"))
    }
  }

  @Test
  fun threeTilesStandInARowAtALargeFont() {
    sourceWithPosts("artist_x", posts = 5)
    tabs.activate(tabs.tabs.value.first().id)

    onPhone(fontScale = 2f) {
      assertEquals(topOf("artist_x-0"), topOf("artist_x-2"))
      assertEquals(true, topOf("artist_x-3") > topOf("artist_x-2"))
    }
  }
}
