package dev.marzahn.sankaku.features.post

import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.data.PostsRepository
import dev.marzahn.sankaku.tabs.COUNT_PILL
import dev.marzahn.sankaku.tabs.LocalQueueSwipe
import dev.marzahn.sankaku.tabs.LocalTabEntry
import dev.marzahn.sankaku.tabs.QueueSwipeState
import dev.marzahn.sankaku.tabs.SwipeWays
import dev.marzahn.sankaku.tabs.TabEntry
import dev.marzahn.sankaku.tabs.TabsController
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import org.junit.jupiter.api.Tag
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("viewer")
class PillOutsideAMovedPostTest {
  private val post = PostDto(
    id = "kept",
    md5 = "md5-kept",
    rating = "s",
    status = "active",
    fileType = "image/png",
    fileWidth = 300,
    fileHeight = 400,
  )
  private val fixture = TestKoin()

  @BeforeTest
  fun holdThePost() {
    fixture.start()
    runBlocking { fixture.get<PostsRepository>().hold(post) }
  }

  @AfterTest
  fun stop() = fixture.stop()

  @Test
  fun thePillStaysWholeWhereItStoodAsThePostSlidesFromUnderIt() = runDesktopComposeUiTest(412, 915) {
    val route = Route.Post(post.id, post.md5, originTags = emptyList())
    val tabs = fixture.get<TabsController>()
    tabs.open(route, background = false)
    val swipe = QueueSwipeState(TestScope(), snap()) { true }.apply {
      ways = SwipeWays.Both
      width = 412
    }
    setContent {
      SankakuTheme {
        CompositionLocalProvider(
          LocalTabEntry provides TabEntry(tabs.activeTab, "post"),
          LocalQueueSwipe provides swipe,
        ) {
          Box(Modifier.graphicsLayer { translationX = swipe.offset }) { PostScreen(route, touch = true) }
        }
      }
    }
    waitForIdle()
    val atRest = pillBounds()

    runOnIdle {
      swipe.start()
      swipe.dragBy(-206f)
    }
    waitForIdle()

    assertEquals(atRest, pillBounds())
  }

  private fun ComposeUiTest.pillBounds() = onNodeWithTag(COUNT_PILL).fetchSemanticsNode().boundsInRoot
}
