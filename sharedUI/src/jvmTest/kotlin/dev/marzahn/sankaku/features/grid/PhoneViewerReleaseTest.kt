package dev.marzahn.sankaku.features.grid

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import dev.marzahn.sankaku.ActiveTab
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabContent
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.features.post.FakeVideoPlayers
import dev.marzahn.sankaku.features.post.LocalVideoPlayback
import dev.marzahn.sankaku.tabs.FileTabStateStore
import dev.marzahn.sankaku.tabs.TabsController
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import java.lang.ref.Reference
import java.lang.ref.WeakReference
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class PhoneViewerReleaseTest {
  private val players = FakeVideoPlayers()
  private val fixture = GridScreenFixture(playback = players.playback)

  @BeforeTest
  fun start() = fixture.start()

  @AfterTest
  fun stop() = fixture.stop()

  @Test
  fun openingAndLeavingTwentyKeptPostsRetainsNoDisposedViewerCoordinates() = runDesktopComposeUiTest(
    width = 412,
    height = 915,
  ) {
    val tabs = TabsController(FileTabStateStore(InMemoryTextFile(null)))
    val navigator = TabsNavigator(tabs)
    val posts = keptPosts(21)
    posts.keys.forEachIndexed { index, id ->
      tabs.open(Route.Post(id, md5 = null, originTags = emptyList()), background = index > 0)
    }

    var hostCoords: LayoutCoordinates? = null
    setContent { KeptPostViewerHost(tabs, navigator, posts) { hostCoords = it } }
    waitForIdle()
    val hostAncestors = generateSequence(hostCoords) { it.parentLayoutCoordinates }.toSet()

    val disposed = mutableListOf<WeakReference<Any>>()
    val retainedModifiers = mutableListOf<Modifier>()
    val anyNode = SemanticsMatcher("any") { true }
    val viewerRoot = isFocusable()
    repeat(20) { _ ->
      val rootInfo = onAllNodes(viewerRoot, useUnmergedTree = true)
        .fetchSemanticsNodes()
        .map { node -> node.layoutInfo }
        .first { info -> info.coordinates !in hostAncestors }
      for (entry in rootInfo.getModifierInfo()) {
        retainedModifiers += entry.modifier
      }
      val nodes = onAllNodes(anyNode, useUnmergedTree = true).fetchSemanticsNodes()
      for (node in nodes) {
        val info = node.layoutInfo
        if (info.coordinates in hostAncestors) continue
        disposed += WeakReference(info)
        for (entry in info.getModifierInfo()) {
          disposed += WeakReference(entry.coordinates)
        }
      }
      runOnIdle { tabs.next() }
      waitForIdle()
    }
    assertTrue(retainedModifiers.isNotEmpty(), "expected PhoneViewer root to install modifiers")

    val retained = awaitRetainedCount(disposed)
    Reference.reachabilityFence(retainedModifiers)
    Reference.reachabilityFence(disposed)
    assertEquals(0, retained, "disposed viewers still keep $retained LayoutCoordinates/LayoutNodes alive")
  }

  @Composable
  private fun KeptPostViewerHost(
    tabs: TabsController,
    navigator: TabsNavigator,
    posts: Map<String, PostDto>,
    onHostPlaced: (LayoutCoordinates) -> Unit,
  ) {
    SankakuTheme {
      CompositionLocalProvider(LocalVideoPlayback provides players.playback) {
        SharedTransitionLayout {
          val entryProvider: (NavKey) -> NavEntry<NavKey> = { key ->
            NavEntry(key) {
              val post = checkNotNull(posts[(key as Route.Post).id])
              AnimatedVisibility(true, enter = EnterTransition.None, exit = ExitTransition.None) {
                PhoneViewer(
                  index = 0,
                  postAt = { post },
                  loadedCount = 1,
                  hasMore = false,
                  sharedId = null,
                  visibilityScope = this,
                  onShow = {},
                  onClose = {},
                  mode = ViewerMode.Tab,
                )
              }
            }
          }
          Box(Modifier.fillMaxSize().onGloballyPositioned(onHostPlaced)) {
            val open by tabs.tabs.collectAsState()
            val activeId by tabs.active.collectAsState()
            val active = open.first { it.id == activeId }
            TabContent(shown = true, open, tabs.evicted) { holder ->
              ActiveTab(active, tabs, navigator, holder, entryProvider)
            }
          }
        }
      }
    }
  }

  private fun keptPosts(count: Int): Map<String, PostDto> = (1..count).associate { n ->
    val video = n % 4 == 0
    val id = "kept-$n"
    id to PostDto(
      id = id,
      md5 = "md5-$n",
      rating = "s",
      status = "active",
      fileType = if (video) "video/mp4" else "image/png",
      fileWidth = 300,
      fileHeight = 400,
      sampleUrl = if (video) "https://v.sankakucomplex.com/data/v$n.mp4" else null,
    )
  }

  @Suppress("ExplicitGarbageCollectionCall")
  private fun awaitRetainedCount(refs: List<WeakReference<Any>>): Int {
    repeat(GC_ROUNDS) { _ ->
      System.gc()
      if (refs.all { it.get() == null }) return 0
    }
    return refs.count { it.get() != null }
  }

  private companion object {
    const val GC_ROUNDS = 50
  }
}
