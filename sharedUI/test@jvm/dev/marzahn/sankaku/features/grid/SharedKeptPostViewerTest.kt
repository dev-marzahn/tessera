package dev.marzahn.sankaku.features.grid

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabContent
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.TouchTabHost
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.api.dto.TagDto
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.features.post.FakeVideoPlayers
import dev.marzahn.sankaku.features.post.LocalVideoPlayback
import dev.marzahn.sankaku.features.post.PostPicture
import dev.marzahn.sankaku.shell.PostHandoff
import dev.marzahn.sankaku.tabs.ClosedTabUndo
import dev.marzahn.sankaku.tabs.FileTabStateStore
import dev.marzahn.sankaku.tabs.MoveRules
import dev.marzahn.sankaku.tabs.QueueSwipeHost
import dev.marzahn.sankaku.tabs.TabsController
import dev.marzahn.sankaku.tabs.noUpNext
import dev.marzahn.sankaku.testing.OFF_THREAD_WAIT_TIMEOUT_MS
import dev.marzahn.sankaku.testing.awaitUntil
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Tag

private const val LANDING_FRAMES = 60

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("viewer")
class SharedKeptPostViewerTest {
  private val players = FakeVideoPlayers()
  private val fixture = GridScreenFixture(playback = players.playback, images = true)
  private val handleMatcher =
    hasContentDescription("Details") and SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription)

  @BeforeTest
  fun start() = fixture.start()

  @AfterTest
  fun stop() = fixture.stop()

  @Test
  fun consecutiveKeptPostsShareOneViewerAndResetPerPostState() = runDesktopComposeUiTest(
    width = 412,
    height = 915,
  ) {
    val tabs = TabsController(FileTabStateStore(InMemoryTextFile(null)))
    val navigator = TabsNavigator(tabs)
    val posts = listOf(
      keptImage("kept-1", "alpha_tag", "alpha_detail"),
      keptImage("kept-2", "beta_tag", "beta_detail"),
      keptVideo("kept-3", "gamma_tag", "gamma_detail"),
      keptVideo("kept-4", "delta_tag", "delta_detail"),
    )
    val byId = openKeptTabs(tabs, posts)

    var viewerMounts = 0
    var viewerDisposes = 0
    setContent {
      SharedKeptPostHost(tabs, navigator, byId, PostHandoff(), { viewerMounts++ }, { viewerDisposes++ })
    }
    waitForIdle()
    assertEquals(1 to 0, viewerMounts to viewerDisposes)

    zoomPicture()
    runOnIdle { tabs.next() }
    waitForIdle()
    assertEquals(1 to 0, viewerMounts to viewerDisposes)
    assertTrue(handleTop() < 900f, "swipe resets zoom and restores sheet handle")
    assertCollapsedShowing("beta tag", absent = "alpha tag")

    scrollDetailsTo("beta extra 79")
    runOnIdle { tabs.next() }
    waitForIdle()
    assertEquals(1 to 0, viewerMounts to viewerDisposes)
    assertCollapsedShowing("gamma tag", absent = "beta detail")
    onNode(handleMatcher).performClick()
    waitForIdle()
    assertEquals("Half expanded", sheetState())
    assertEquals(0f, detailsScroll())
    assertTrue(hasText("gamma detail"))

    val videoPlayer = players.live.single()
    runOnIdle { videoPlayer.seekTo(0.6f) }
    waitForIdle()
    val seeksBeforeNextVideo = videoPlayer.seeks.size

    runOnIdle { tabs.next() }
    waitForIdle()
    assertEquals(1 to 0, viewerMounts to viewerDisposes)
    assertCollapsedShowing("delta tag", absent = "gamma detail")
    assertEquals(seeksBeforeNextVideo, videoPlayer.seeks.size, "video position must not carry to next post")

    runOnIdle { tabs.previous() }
    waitForIdle()
    assertEquals(1 to 0, viewerMounts to viewerDisposes)
    assertTrue(hasText("gamma tag"))
    assertTrue(!hasText("delta detail"))
  }

  private fun openKeptTabs(tabs: TabsController, posts: List<PostDto>): Map<String, PostDto> {
    posts.forEach { post ->
      tabs.openInBlock(listOf(Route.Post(post.id, md5 = post.md5, originTags = emptyList())))
    }
    tabs.activate(tabs.tabs.value.first { (it.top as? Route.Post)?.id == posts.first().id }.id)
    return posts.associateBy(PostDto::id)
  }

  private fun ComposeUiTest.zoomPicture() {
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) {
      onRoot().performTouchInput { doubleClick(center) }
      waitForIdle()
      handleTop() >= 900f
    }
    assertTrue(handleTop() >= 900f, "zoom hides sheet handle off-screen")
  }

  private fun ComposeUiTest.assertCollapsedShowing(title: String, absent: String) {
    assertEquals("Collapsed", sheetState())
    assertTrue(hasText(title))
    assertTrue(!hasText(absent))
  }

  private fun ComposeUiTest.scrollDetailsTo(tag: String) {
    onNode(handleMatcher).performClick()
    waitForIdle()
    assertEquals("Half expanded", sheetState())
    onNodeWithText(tag).performScrollTo()
    waitForIdle()
    assertTrue(detailsScroll() > 0f, "details scrolled")
  }

  @Test
  fun backFromTagSearchRestoresKeptPostSheetScrollAndVideoPlace() = runDesktopComposeUiTest(
    width = 412,
    height = 915,
  ) {
    val tabs = TabsController(FileTabStateStore(InMemoryTextFile(null)))
    val navigator = TabsNavigator(tabs)
    val post = keptVideo("kept-1", "alpha_tag", "alpha_detail")
    tabs.openInBlock(listOf(Route.Post(post.id, md5 = post.md5, originTags = emptyList())))
    tabs.activate(tabs.tabs.value.first { (it.top as? Route.Post)?.id == "kept-1" }.id)

    setContent {
      SharedKeptPostHost(
        tabs = tabs,
        navigator = navigator,
        posts = mapOf(post.id to post),
        handoff = PostHandoff(),
        onMount = {},
        onDispose = {},
      )
    }
    waitForIdle()

    val player = players.live.single()
    runOnIdle { player.seekTo(0.6f) }
    onNode(handleMatcher).performClick()
    waitForIdle()
    assertEquals("Half expanded", sheetState())
    onNodeWithText("alpha extra 79").performScrollTo()
    waitForIdle()
    val savedStop = sheetState()
    val savedScroll = detailsScroll()
    assertTrue(savedStop == "Half expanded" || savedStop == "Expanded")
    assertTrue(savedScroll > 0f)

    runOnIdle { navigator.goTo(Route.Grid(listOf("detour"))) }
    waitForIdle()
    onNodeWithText("detour-grid").assertIsDisplayed()

    runOnIdle { navigator.goBack() }
    waitForIdle()
    assertEquals(savedStop, sheetState())
    assertEquals(savedScroll, detailsScroll(), 1f)
    assertEquals(0.6f, players.live.single().position, 0.01f)
  }

  @Test
  fun swipingBackBetweenKeptPostsRestoresSavedStateWithoutCarry() = runDesktopComposeUiTest(
    width = 412,
    height = 915,
  ) {
    val tabs = TabsController(FileTabStateStore(InMemoryTextFile(null)))
    val navigator = TabsNavigator(tabs)
    val posts = listOf(
      keptVideo("kept-1", "alpha_tag", "alpha_detail"),
      keptVideo("kept-2", "beta_tag", "beta_detail"),
    )
    val byId = openKeptTabs(tabs, posts)

    var viewerMounts = 0
    var viewerDisposes = 0
    setContent {
      SharedKeptPostHost(tabs, navigator, byId, PostHandoff(), { viewerMounts++ }, { viewerDisposes++ })
    }
    waitForIdle()

    val player = players.live.single()
    runOnIdle { player.seekTo(0.6f) }
    scrollDetailsTo("alpha extra 79")
    val savedStop = sheetState()
    val savedScroll = detailsScroll()

    val seeksBeforeSecond = player.seeks.size
    runOnIdle { tabs.next() }
    waitForIdle()
    assertEquals(1 to 0, viewerMounts to viewerDisposes)
    assertCollapsedShowing("beta tag", absent = "alpha detail")
    assertEquals(seeksBeforeSecond, player.seeks.size, "video position must not carry")
    onNode(handleMatcher).performClick()
    waitForIdle()
    assertEquals(0f, detailsScroll(), "details scroll must not carry")

    runOnIdle { tabs.previous() }
    waitForIdle()
    assertEquals(1 to 0, viewerMounts to viewerDisposes)
    assertEquals(savedStop, sheetState())
    assertEquals(savedScroll, detailsScroll(), 1f)
    assertEquals(0.6f, players.live.single().position, 0.01f)
  }

  @Test
  fun aPostLeftWithDetailsHalfOpenLandsWithThemHalfOpen() =
    assertDetailsHoldStillFromLandingOn(stepsUp = 1, leftAt = "Half expanded")

  @Test
  fun aPostLeftWithDetailsFullyOpenLandsWithThemFullyOpen() =
    assertDetailsHoldStillFromLandingOn(stepsUp = 2, leftAt = "Expanded")

  @Test
  fun aPostComeBackToFromOneWithItsControlsHiddenLandsWithDetailsHalfOpen() =
    assertDetailsHoldStillFromLandingOn(stepsUp = 1, leftAt = "Half expanded") { hideControls() }

  @Test
  fun aPostComeBackToFromOneWithItsControlsHiddenLandsWithDetailsFullyOpen() =
    assertDetailsHoldStillFromLandingOn(stepsUp = 2, leftAt = "Expanded") { hideControls() }

  private fun ComposeUiTest.hideControls() {
    onRoot().performTouchInput { click(center) }
    waitForIdle()
    assertTrue(handleTop() >= 900f, "a tap on the picture hides the sheet handle off-screen")
  }

  private fun assertDetailsHoldStillFromLandingOn(
    stepsUp: Int,
    leftAt: String,
    onTheNextPost: ComposeUiTest.() -> Unit = {},
  ) = runDesktopComposeUiTest(
    width = 412,
    height = 915,
  ) {
    val tabs = TabsController(FileTabStateStore(InMemoryTextFile(null)))
    val posts = listOf(
      keptImage("kept-1", "alpha_tag", "alpha_detail"),
      keptImage("kept-2", "beta_tag", "beta_detail").copy(fileType = "image/gif"),
    )
    val byId = openKeptTabs(tabs, posts)
    setContent { SharedKeptPostHost(tabs, TabsNavigator(tabs), byId, PostHandoff(), onMount = {}, onDispose = {}) }
    repeat(stepsUp) {
      onNode(handleMatcher).performClick()
      waitForIdle()
    }
    assertEquals(leftAt, sheetState())
    val topWhenLeft = handleTop()
    runOnIdle { tabs.next() }
    waitForIdle()
    assertCollapsedShowing("beta tag", absent = "alpha tag")
    onTheNextPost()

    mainClock.autoAdvance = false
    runOnUiThread { tabs.previous() }
    val tops = buildList {
      repeat(LANDING_FRAMES) {
        mainClock.advanceTimeByFrame()
        runWithoutImplicitWait { if (hasText("alpha tag")) add(handleTop()) }
      }
    }

    assertTrue(tops.isNotEmpty(), "the post never landed")
    assertEquals(List(tops.size) { topWhenLeft }, tops)
  }

  @Test
  fun handoffToKeptPostDoesNotRebuildViewerWhenHandoffFinishes() = runDesktopComposeUiTest(
    width = 412,
    height = 915,
  ) {
    val tabs = TabsController(FileTabStateStore(InMemoryTextFile(null)))
    val navigator = TabsNavigator(tabs)
    val posts = listOf(
      keptImage("kept-1", "alpha_tag", "alpha_detail"),
      keptImage("kept-2", "beta_tag", "beta_detail"),
      keptImage("kept-3", "gamma_tag", "gamma_detail"),
    )
    val byId = posts.associateBy(PostDto::id)
    posts.forEach { post ->
      tabs.openInBlock(listOf(Route.Post(post.id, md5 = post.md5, originTags = emptyList())))
    }
    val tab1 = tabs.tabs.value.first { (it.top as? Route.Post)?.id == "kept-1" }
    val tab2 = tabs.tabs.value.first { (it.top as? Route.Post)?.id == "kept-2" }
    tabs.activate(tab1.id)

    val handoff = PostHandoff()
    var scope: CoroutineScope? = null
    var viewerMounts = 0
    var viewerDisposes = 0
    setContent {
      scope = rememberCoroutineScope()
      SharedKeptPostHost(
        tabs = tabs,
        navigator = navigator,
        posts = byId,
        handoff = handoff,
        onMount = { viewerMounts++ },
        onDispose = { viewerDisposes++ },
      )
    }
    waitForIdle()
    assertEquals(1, viewerMounts)
    assertEquals(0, viewerDisposes)

    runOnIdle {
      checkNotNull(scope).launch {
        handoff.open(from = tab1.id, postId = "kept-2", active = { tabs.active.value }) {
          tabs.activate(tab2.id)
        }
      }
    }
    waitForIdle()
    assertEquals(null, handoff.current)
    assertEquals(2, viewerMounts, "entering kept post must not rebuild when handoff finishes")
    assertEquals(1, viewerDisposes, "only leaving kept post should dispose")

    runOnIdle { tabs.next() }
    waitForIdle()
    assertEquals(2, viewerMounts, "next swipe reuses the settled slot")
    assertEquals(1, viewerDisposes)
    assertTrue(hasText("gamma tag"))
  }

  @Test
  fun draggingAKeptPostDownWithItsDetailsComposedShowsTheNextOne() = runDesktopComposeUiTest(
    width = 412,
    height = 915,
  ) {
    val tabs = TabsController(FileTabStateStore(InMemoryTextFile(null)), moveRules = MoveRules.Path)
    val posts = listOf(
      keptImage("kept-1", "alpha_tag", "alpha_detail"),
      keptImage("kept-2", "beta_tag", "beta_detail"),
      keptImage("kept-3", "gamma_tag", "gamma_detail"),
    )
    val byId = openKeptTabs(tabs, posts)
    val navigator = TabsNavigator(tabs)
    val handoff = PostHandoff()
    val undo = ClosedTabUndo(tabs)
    val upNext = noUpNext(tabs)
    setContent {
      val activeId by tabs.active.collectAsState()
      QueueSwipeHost(
        active = tabs.tabs.collectAsState().value.first { it.id == activeId },
        tabs = tabs,
        upNext = upNext,
        undo = undo,
        preload = { _, _ -> emptyMap() },
        content = {
          SharedKeptPostHost(
            tabs,
            navigator,
            byId,
            handoff,
            onMount = {},
            onDispose = {},
            onDragClose = { undo.dragClose(tabs.activeTab.id, upNext) },
          )
        },
      )
    }
    mainClock.advanceTimeBy(1_000)
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { hasText("alpha detail") }

    onRoot().performTouchInput {
      down(Offset(centerX, height / 3f))
      repeat(12) { moveBy(Offset(0f, 40f)) }
    }
    waitForIdle()
    onNodeWithText("Next: ", substring = true, useUnmergedTree = true).assertExists()
    onRoot().performTouchInput { up() }
    waitForIdle()

    assertEquals("kept-2", (tabs.activeTab.top as? Route.Post)?.id)
    assertCollapsedShowing("beta tag", absent = "alpha tag")
  }

  @Composable
  private fun SharedKeptPostHost(
    tabs: TabsController,
    navigator: TabsNavigator,
    posts: Map<String, PostDto>,
    handoff: PostHandoff,
    onMount: () -> Unit,
    onDispose: () -> Unit,
    onDragClose: (() -> Unit)? = null,
  ) {
    SankakuTheme {
      CompositionLocalProvider(LocalVideoPlayback provides players.playback) {
        SharedTransitionLayout {
          val entryProvider: (NavKey) -> NavEntry<NavKey> = { key ->
            NavEntry(key) {
              when (key) {
                is Route.Post -> {
                  DisposableEffect(Unit) {
                    onMount()
                    onDispose(onDispose)
                  }
                  val post = checkNotNull(posts[key.id])
                  AnimatedVisibility(true, enter = EnterTransition.None, exit = ExitTransition.None) {
                    PhoneViewer(
                      index = 0,
                      pictureAt = { PostPicture.Loaded(post) },
                      loadedCount = 1,
                      hasMore = false,
                      sharedId = null,
                      visibilityScope = this,
                      card = remember { ViewerCard(startOpen = true) },
                      onShow = {},
                      onClose = navigator::goBack,
                      opening = ViewerOpening.Post(post.id),
                      mode = ViewerMode.Tab,
                      onDragClose = onDragClose,
                    )
                  }
                }
                else -> Box(Modifier.fillMaxSize()) { Text("detour-grid") }
              }
            }
          }
          val open by tabs.tabs.collectAsState()
          val activeId by tabs.active.collectAsState()
          val active = open.first { it.id == activeId }
          TabContent(shown = true, open, tabs.evicted) { tabStates ->
            TouchTabHost(tabs, navigator, tabStates, handoff, active, open, entryProvider)
          }
        }
      }
    }
  }

  private fun ComposeUiTest.hasText(text: String): Boolean =
    onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

  private fun ComposeUiTest.sheetState(): String? =
    onNode(handleMatcher).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)

  private fun ComposeUiTest.handleTop(): Float =
    onNode(handleMatcher).fetchSemanticsNode().boundsInRoot.top

  private fun ComposeUiTest.detailsScroll(): Float =
    onNode(hasScrollAction() and hasAnyAncestor(hasScrollAction()))
      .fetchSemanticsNode()
      .config
      .getOrNull(SemanticsProperties.VerticalScrollAxisRange)
      ?.value
      ?.invoke() ?: 0f

  private fun keptImage(id: String, tag: String, detailTag: String) = PostDto(
    id = id,
    md5 = "md5-$id",
    rating = "s",
    status = "active",
    fileType = "image/png",
    fileWidth = 300,
    fileHeight = 400,
    previewUrl = "https://v.sankakucomplex.com/data/preview/$id.png",
    sampleUrl = "https://v.sankakucomplex.com/data/sample/$id.png",
    tags = buildTags(id, tag, detailTag),
  )

  private fun keptVideo(id: String, tag: String, detailTag: String) = PostDto(
    id = id,
    md5 = "md5-$id",
    rating = "s",
    status = "active",
    fileType = "video/mp4",
    fileWidth = 400,
    fileHeight = 300,
    sampleUrl = "https://v.sankakucomplex.com/data/$id.mp4",
    tags = buildTags(id, tag, detailTag),
  )

  private fun buildTags(id: String, tag: String, detailTag: String): List<TagDto> {
    val prefix = tag.substringBefore('_')
    return buildList {
      add(TagDto(id = "$id-t", name = tag, type = 4))
      add(TagDto(id = "$id-d", name = detailTag, type = 0))
      repeat(80) { i -> add(TagDto(id = "$id-e$i", name = "${prefix}_extra_$i", type = 0)) }
    }
  }
}
