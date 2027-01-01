package dev.marzahn.sankaku.features.post

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.snap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.asImage
import coil3.memory.MemoryCache
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.features.grid.DETAILS_TO_COME
import dev.marzahn.sankaku.features.grid.PhoneViewer
import dev.marzahn.sankaku.features.grid.SheetStop
import dev.marzahn.sankaku.features.grid.ViewerCard
import dev.marzahn.sankaku.features.grid.ViewerMode
import dev.marzahn.sankaku.features.grid.ViewerOpening
import dev.marzahn.sankaku.features.grid.viewerSheetKey
import dev.marzahn.sankaku.tabs.COUNT_PILL
import dev.marzahn.sankaku.tabs.LocalQueuePictureSwipe
import dev.marzahn.sankaku.tabs.LocalQueueSwipe
import dev.marzahn.sankaku.tabs.LocalTabEntry
import dev.marzahn.sankaku.tabs.PeekWords
import dev.marzahn.sankaku.tabs.PicturePeek
import dev.marzahn.sankaku.tabs.QueuePictureSwipe
import dev.marzahn.sankaku.tabs.QueueSwipeState
import dev.marzahn.sankaku.tabs.SwipeWays
import dev.marzahn.sankaku.tabs.TabEntry
import dev.marzahn.sankaku.tabs.TabsController
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.testing.mockEngine
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import org.jetbrains.skia.Bitmap
import org.junit.jupiter.api.Tag
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val WIDTH = 412
private const val HEIGHT = 915

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("viewer")
class PostScreenSavedPictureTest {
  private val route = Route.Post("kept", "saved", originTags = emptyList())
  private val loader = ImageLoader.Builder(PlatformContext.INSTANCE)
    .memoryCache { MemoryCache.Builder().maxSizeBytes(1024 * 1024).build() }
    .build()
  private val fixture = TestKoin(
    overrides = { single<ImageLoader> { loader } },
    engine = { mockEngine { awaitCancellation() } },
  )
  private val detailsSheet = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and
    hasAnyDescendant(
      hasContentDescription("Details") and SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription),
    )

  @BeforeTest
  fun saveThePreview() {
    val preview = Bitmap().apply { allocN32Pixels(30, 40) }.asImage()
    loader.memoryCache!![MemoryCache.Key("saved-Preview")] = MemoryCache.Value(preview)
    fixture.start()
  }

  @AfterTest
  fun stop() = fixture.stop()

  @Test
  fun aScreenReaderHearsThatThePostIsLoadingOverItsSavedPreview() = runDesktopComposeUiTest(WIDTH, HEIGHT) {
    setContent {
      SankakuTheme { PostScreen(route, touch = true) }
    }

    onNodeWithContentDescription(LoadingPostDescription).assertExists()
  }

  @Test
  fun theBarStaysPutOnASwipeThroughFindsWhileThePostLoadsOverItsPreview() = runDesktopComposeUiTest(WIDTH, HEIGHT) {
    val tabs = fixture.get<TabsController>()
    tabs.openInBlock(listOf(route))
    val tab = tabs.tabs.value.single { it.top == route }
    tabs.activate(tab.id)
    val swipe = QueueSwipeState(TestScope(), snap()) { true }.apply {
      ways = SwipeWays.Both
      width = WIDTH
      waysThroughFinds = SwipeWays.Both
    }
    val nextFind = PicturePeek(PeekWords(kind = null, title = "next find"), picture = null)
    val pictureSwipe = QueuePictureSwipe(swipe, tab.id, previous = null, next = nextFind, mutableStateOf(0))
    setContent {
      SankakuTheme {
        CompositionLocalProvider(
          LocalTabEntry provides TabEntry(tab, "post"),
          LocalQueueSwipe provides swipe,
          LocalQueuePictureSwipe provides pictureSwipe,
        ) { PostScreen(route, touch = true) }
      }
    }
    onNodeWithContentDescription(LoadingPostDescription).assertExists()
    val atRest = onNodeWithTag(COUNT_PILL).getBoundsInRoot()

    runOnIdle {
      swipe.start()
      swipe.dragBy(-200f)
    }
    waitForIdle()

    assertEquals(-200f, pictureSwipe.offset(), "the viewer moves the picture, so the page stands still")
    assertEquals(atRest, onNodeWithTag(COUNT_PILL).getBoundsInRoot())
  }

  @Test
  fun detailsLeftOpenStandWhereTheyWereWhileThePostLoads() = runDesktopComposeUiTest(WIDTH, HEIGHT) {
    val preview = checkNotNull(savedPreview(route, loader))
    var picture by mutableStateOf<PostPicture>(preview)
    val leftHalfOpen = SaveableStateRegistry(
      mapOf(viewerSheetKey(route.id) to listOf(mutableStateOf(SheetStop.Half.name))),
      canBeSaved = { true },
    )
    setContent {
      SankakuTheme {
        CompositionLocalProvider(LocalSaveableStateRegistry provides leftHalfOpen) { LoneViewer { picture } }
      }
    }
    val whileLoading = onNodeWithTag(DETAILS_TO_COME).getBoundsInRoot()

    runOnIdle { picture = PostPicture.Loaded(preview.post) }
    waitForIdle()

    onNodeWithTag(DETAILS_TO_COME).assertDoesNotExist()
    assertEquals(whileLoading, onNode(detailsSheet).getBoundsInRoot())
  }

  @Composable
  private fun LoneViewer(picture: () -> PostPicture) {
    SharedTransitionLayout {
      AnimatedVisibility(true, enter = EnterTransition.None, exit = ExitTransition.None) {
        PhoneViewer(
          index = 0,
          pictureAt = { picture() },
          loadedCount = 1,
          hasMore = false,
          sharedId = null,
          visibilityScope = this,
          card = remember { ViewerCard(startOpen = true) },
          onShow = {},
          onClose = {},
          opening = ViewerOpening.Post(route.id),
          mode = ViewerMode.Tab,
        )
      }
    }
  }
}
