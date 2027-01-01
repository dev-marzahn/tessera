package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PostType
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.testing.CompositionWithoutUi
import dev.marzahn.sankaku.testing.ResumedLifecycle
import dev.marzahn.sankaku.testing.runCompositionWithoutUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.Tag
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
@Tag("queue")
class QueueWallLeavingTest {
  private val scope = CoroutineScope(SupervisorJob())
  private val tabs = TabsController()
  private val seen = SeenStore(InMemoryTextFile())
  private val lifecycle = ResumedLifecycle()
  private val previews = previewsWithoutNetwork(scope, PrivacySettings(InMemoryTextFile()))
  private val loaded = TabPosts { ids ->
    flowOf(ids.associateWith { TabPost(favourited = false, emptyList(), rating = "s", PostType.Video) })
  }
  private var leaving by mutableStateOf(false)
  private val frames = mutableListOf<Wall>()

  @BeforeTest
  fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

  @AfterTest
  fun tearDown() {
    scope.cancel()
    Dispatchers.resetMain()
  }

  private fun onTheWall(gOnly: Boolean, test: CompositionWithoutUi.() -> Unit) = runCompositionWithoutUi {
    for (id in listOf("p1", "p2")) {
      tabs.openInBlock(listOf(Route.Post(id, md5 = "m$id", originTags = emptyList(), label = id, rating = null)))
    }
    setContent {
      CompositionLocalProvider(LocalLifecycleOwner provides lifecycle) {
        val wall = rememberWall(leaving, tabs, loaded, seen, previews, gOnly, QueueFilter.All, query = null)
        SideEffect { frames += wall }
      }
    }
    test()
  }

  private fun Wall.pictures() = blocks.flatMap { it.tiles }.filterIsInstance<WallTile>().map { it.tab.title to it.type }

  private fun assertTheSamePicturesInEveryFrame(gOnly: Boolean) = onTheWall(gOnly) {
    val shown = frames.last().pictures()
    assertEquals(listOf("p1" to PostType.Video, "p2" to PostType.Video), shown)
    frames.clear()

    change { leaving = true }
    change { leaving = false }

    assertEquals(setOf(shown), frames.map { it.pictures() }.toSet())
  }

  @Test
  fun aPageThatStartsToCloseAndStaysOpenKeepsItsPicturesAndBadges() = assertTheSamePicturesInEveryFrame(gOnly = false)

  @Test
  fun aPageThatStartsToCloseAndStaysOpenKeepsThemWithGOnlyOn() = assertTheSamePicturesInEveryFrame(gOnly = true)

  @Test
  fun aClosingPageKeepsItsListUntilItStaysOpen() = onTheWall(gOnly = false) {
    val open = frames.last()
    frames.clear()

    change {
      leaving = true
      tabs.openInBlock(listOf(keptPost("p3")))
    }
    change { tabs.openInBlock(listOf(keptPost("p4"))) }
    assertEquals(setOf(open), frames.toSet())

    change { leaving = false }
    assertEquals(listOf("p1", "p2", "p3", "p4"), frames.last().pictures().map { it.first })
  }
}
