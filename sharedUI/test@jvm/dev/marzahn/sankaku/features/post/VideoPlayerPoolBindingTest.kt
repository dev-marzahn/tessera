package dev.marzahn.sankaku.features.post

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import dev.marzahn.sankaku.ActiveTab
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabContent
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.UnderQueuePage
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.rememberQueuePageTransitions
import dev.marzahn.sankaku.tabs.FileTabStateStore
import dev.marzahn.sankaku.tabs.TabsController
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("viewer")
class VideoPlayerPoolBindingTest {
  private class PooledFakePlayback(
    private val lease: PlayerLease<Int>,
    private val delegate: FakeVideoPlayback = FakeVideoPlayback(),
  ) : VideoPlayback by delegate {
    override fun release() = lease.release { delegate.release() }
  }

  @Composable
  private fun QueueShell(
    tabs: TabsController,
    navigator: TabsNavigator,
    pool: VideoPlayerPool<Int>,
    acquiredByTab: MutableList<Int>,
    queuePageOpen: Boolean,
  ) {
    val createPlayback: @Composable () -> VideoPlayback = {
      remember {
        val id = pool.acquire().also { acquiredByTab += it }
        PooledFakePlayback(PlayerLease(id, pool::returnPlayer))
      }
    }
    val entryProvider: (NavKey) -> NavEntry<NavKey> = { key ->
      NavEntry(key) {
        if ((key as? Route.Post)?.id?.startsWith("v") == true) rememberVideoPlayback()
      }
    }
    CompositionLocalProvider(
      LocalVideoPlayerPoolHold provides pool,
      LocalVideoPlayback provides createPlayback,
    ) {
      val open by tabs.tabs.collectAsState()
      val activeId by tabs.active.collectAsState()
      val active = open.first { it.id == activeId }
      UnderQueuePage(rememberQueuePageTransitions(queuePageOpen)) {
        TabContent(shown = true, open, tabs.evicted) { holder ->
          ActiveTab(active, tabs, navigator, holder, entryProvider)
        }
      }
    }
  }

  @Test
  fun swipingBetweenKeptVideoPostsReusesPooledPlayerAndLeavingQueueDrainsIt() = runComposeUiTest {
    val tabs = TabsController(FileTabStateStore(InMemoryTextFile(null)))
    val navigator = TabsNavigator(tabs)
    listOf("v1", "img", "v2", "v3", "v4").forEachIndexed { index, id ->
      tabs.open(Route.Post(id, md5 = null, originTags = emptyList()), background = index > 0)
    }

    val created = mutableListOf<Int>()
    val destroyed = mutableListOf<Int>()
    val acquiredByTab = mutableListOf<Int>()
    val pool = VideoPlayerPool(
      maxIdle = 3,
      create = { (created.size + 1).also { created += it } },
      reset = {},
      destroy = { destroyed += it },
      scheduleDrain = { run ->
        run()
        DrainCancel {}
      },
    )
    var queuePageOpen by mutableStateOf(false)
    setContent { QueueShell(tabs, navigator, pool, acquiredByTab, queuePageOpen) }

    waitForIdle()
    assertEquals(1, created.size)
    assertEquals(0, destroyed.size)

    runOnIdle { tabs.next() }
    waitForIdle()
    runOnIdle { tabs.next() }
    waitForIdle()
    assertEquals(1, created.size)
    assertEquals(0, destroyed.size)
    assertEquals(listOf(1, 1), acquiredByTab)

    runOnIdle { tabs.next() }
    waitForIdle()
    runOnIdle { tabs.next() }
    waitForIdle()
    assertEquals(2, created.size)
    assertEquals(0, destroyed.size)
    assertEquals(listOf(1, 1, 2, 1), acquiredByTab)

    runOnIdle { queuePageOpen = true }
    waitForIdle()
    assertEquals(2, destroyed.size)
    assertEquals(0, pool.idleCount)
  }
}
