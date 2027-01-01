package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.ComponentRegistry
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.asImage
import coil3.intercept.Interceptor
import coil3.memory.MemoryCache
import coil3.request.ErrorResult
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
import dev.marzahn.sankaku.images.PostImage
import dev.marzahn.sankaku.log.RequestLog
import dev.marzahn.sankaku.net.ConnectivityState
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.shell.MenuBadge
import dev.marzahn.sankaku.testing.ResumedLifecycle
import dev.marzahn.sankaku.ui.UserGestures
import dev.marzahn.sankaku.ui.observeGestures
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
import java.io.IOException
import java.util.concurrent.CopyOnWriteArraySet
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
  private val gestures = UserGestures()
  private val undo = ClosedTabUndo(tabs, gestures = gestures)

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

  private fun sourceWithAPictureOfEachRating(components: ComponentRegistry.Builder.() -> Unit = {}) {
    val loader = ImageLoader.Builder(PlatformContext.INSTANCE)
      .components(components)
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
    lifecycle: LifecycleOwner = ResumedLifecycle(),
    test: ComposeUiTest.() -> Unit,
  ) =
    runDesktopComposeUiTest(width = 427, height = 900) {
      setContent {
        SankakuTheme {
          CompositionLocalProvider(
            LocalDensity provides Density(1f, fontScale),
            LocalLifecycleOwner provides lifecycle,
          ) {
            EndUndoAtNextAction(undo, controller)
            UndoHiddenWhile(true, undo)
            Box(Modifier.observeGestures(gestures)) {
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
                undo = undo,
                gestures = gestures,
              )
            }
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
  fun holdingTheNumberOfAFindOpensItsSheetWithTheEntriesAScreenReaderHas() {
    val user = PhoneUser("U1", "S" to listOf("U1", "U2"))
    user.keeps("r1")

    onPhone(controller = user.tabs) {
      val find = onNodeWithContentDescription("found on U1", substring = true)
      val actions = find.fetchSemanticsNode().config[SemanticsActions.CustomActions]
      assertEquals(listOf("Close"), actions.map { it.label })

      find.performTouchInput { longClick(Offset(16f, 14f)) }
      waitForIdle()
      onNodeWithText("Close").assertIsDisplayed()
    }
  }

  @Test
  fun thePicturesOnScreenAreReadAgainWhenTheUserComesBack() {
    val read = CopyOnWriteArraySet<String>()
    sourceWithAPictureOfEachRating {
      add(
        Interceptor { chain ->
          read += (chain.request.data as PostImage).postId
          ErrorResult(null, chain.request, IOException("no picture"))
        },
      )
    }
    val owner = ResumedLifecycle()

    onPhone(lifecycle = owner) {
      assertEquals(emptySet(), read)
      runOnIdle {
        owner.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        owner.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_START)
      }
      waitUntil { read == setOf("s", "q") }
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

  private fun titles() = tabs.tabs.value.map { it.title }

  @Test
  fun swipingADividerAwayClosesItsSourceAndUndoPutsItBack() {
    sourceWithPosts("artist_x", posts = 2)
    sourceWithPosts("artist_y", posts = 1)
    tabs.activate(tabs.tabs.value.first().id)
    val before = titles()

    onPhone {
      divider("Artist X").performTouchInput { swipeLeft() }
      waitForIdle()

      assertEquals(before - "Artist X", titles())
      onNodeWithContentDescription("Closed “Artist X” · 2 kept stay. Undo available").assertExists()
      onNodeWithText("Undo").assertIsFocused()

      onNodeWithText("Undo").performClick()
      waitForIdle()

      assertEquals(before, titles())
      onNodeWithText("Undo").assertDoesNotExist()
      divider("Artist X").assertIsDisplayed()
    }
  }

  @Test
  fun theUndoLineGoesAtTheNextTouchAndThePillKeepsItsUndo() {
    sourceWithPosts("artist_x", posts = 2)
    tabs.activate(tabs.tabs.value.first().id)

    onPhone {
      closeByItsAction("artist_x-0")
      onNodeWithText("Closed “artist_x-0”").assertExists()

      onNodeWithText("Queue").performTouchInput { click() }
      waitForIdle()

      onNodeWithText("Closed “artist_x-0”").assertDoesNotExist()
      assertEquals("artist_x-0", undo.pending.value?.closed?.title)
    }
  }

  @Test
  fun theUndoLineGoesAtAChangeOfTheQueue() {
    sourceWithPosts("artist_x", posts = 2)
    tabs.activate(tabs.tabs.value.first().id)

    onPhone {
      closeByItsAction("artist_x-0")
      runOnIdle { tabs.open(Route.Grid(listOf("artist_y")), background = true) }
      waitForIdle()

      onNodeWithText("Closed “artist_x-0”").assertDoesNotExist()
    }
  }

  private fun ComposeUiTest.closeByItsAction(description: String) {
    val tile = onNodeWithContentDescription(description, substring = true).fetchSemanticsNode()
    val actions = tile.config[SemanticsActions.CustomActions]
    runOnIdle { actions.single { it.label == "Close" }.action() }
    waitForIdle()
  }

  @Test
  fun closingTheCurrentItemLeavesThePageOpen() {
    sourceWithPosts("artist_x", posts = 3)
    tabs.activate(tab("artist_x-1").id)

    onPhone {
      closeByItsAction("artist_x-1")

      assertEquals(0, dismissals.get())
      onNodeWithContentDescription("Back to ${tabs.activeTab.title}").assertExists()
    }
  }

  @Test
  fun holdingATileOpensItsSheetWhoseCloseClosesIt() {
    sourceWithPosts("artist_x", posts = 2)
    tabs.activate(tabs.tabs.value.first().id)

    onPhone {
      onNodeWithContentDescription("artist_x-0", substring = true).performTouchInput { longClick() }
      waitForIdle()
      onNodeWithText("artist_x-0").assertIsDisplayed()
      onNodeWithText("from Artist X").assertIsDisplayed()
      onNodeWithText("Mark unseen").assertDoesNotExist()

      onNodeWithText("Close").performClick()
      waitForIdle()

      assertEquals(listOf("Browse", "Artist X", "artist_x-1"), titles())
      onNodeWithText("Closed “artist_x-0”").assertIsDisplayed()
    }
  }

  @Test
  fun draggingTheScrollbarToItsEndNamesTheLastSourceAndShowsIt() {
    repeat(12) { sourceWithPosts("artist_$it", posts = 6) }
    tabs.activate(tabs.tabs.value.first().id)

    onPhone {
      onNodeWithTag(SCRUBBER_MARK_TAG).assertExists()
      dragTheScrollbarToItsEnd()

      onNodeWithText("of 13 · 6 kept", substring = true).assertIsDisplayed()
      onNodeWithContentDescription("artist_11-5", substring = true).assertIsDisplayed()
      onNodeWithTag(SCRUBBER_TAG).performTouchInput { up() }
      waitForIdle()
      onNodeWithText("of 13 · 6 kept", substring = true).assertDoesNotExist()
    }
  }

  @Test
  fun draggingTheScrollbarBackUpShowsTheFirstSource() {
    repeat(12) { sourceWithPosts("artist_$it", posts = 6) }
    tabs.activate(tabs.tabs.value.first().id)

    onPhone {
      dragTheScrollbarToItsEnd()
      onNodeWithTag(SCRUBBER_TAG).performTouchInput { moveBy(Offset(0f, -2000f)) }
      waitForIdle()

      onNodeWithContentDescription("artist_0-5", substring = true).assertIsDisplayed()
      onNodeWithContentDescription("artist_11-5", substring = true).assertDoesNotExist()
    }
  }

  @Test
  fun theUndoLineGoesWhileTheScrollbarIsStillHeld() {
    repeat(12) { sourceWithPosts("artist_$it", posts = 6) }
    tabs.activate(tabs.tabs.value.first().id)

    onPhone {
      closeByItsAction("artist_0-0")
      onNodeWithText("Closed “artist_0-0”").assertExists()

      dragTheScrollbarToItsEnd()

      onNodeWithText("Closed “artist_0-0”").assertDoesNotExist()
      assertEquals("artist_0-0", undo.pending.value?.closed?.title)
    }
  }

  @Test
  fun theScrollbarReachesTheLastDividerAtALargeFont() {
    repeat(60) { sourceWithPosts("artist_$it", posts = 0) }
    tabs.activate(tabs.tabs.value.first().id)

    onPhone(fontScale = 2f) {
      dragTheScrollbarToItsEnd()
      onNodeWithTag(SCRUBBER_TAG).performTouchInput { up() }
      waitForIdle()

      divider("Artist 59").assertIsDisplayed()
    }
  }

  private fun ComposeUiTest.dragTheScrollbarToItsEnd() {
    onNodeWithTag(SCRUBBER_TAG).performTouchInput {
      down(center)
      repeat(20) { moveBy(Offset(0f, 100f), delayMillis = 16) }
    }
    waitForIdle()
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
