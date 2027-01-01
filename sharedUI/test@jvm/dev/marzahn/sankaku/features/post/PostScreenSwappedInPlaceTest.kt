package dev.marzahn.sankaku.features.post

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.api.dto.TagDto
import dev.marzahn.sankaku.data.PostsRepository
import dev.marzahn.sankaku.testing.OFF_THREAD_WAIT_TIMEOUT_MS
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.testing.awaitUntil
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("viewer")
class PostScreenSwappedInPlaceTest {
  private val left = picture("left")
  private val landedOn = picture("landed")
  private val fixture = TestKoin()

  @BeforeTest
  fun holdBothPosts() {
    fixture.start()
    runBlocking {
      fixture.get<PostsRepository>().hold(left)
      fixture.get<PostsRepository>().hold(landedOn)
    }
  }

  @AfterTest
  fun stop() = fixture.stop()

  @Test
  fun theScreenShowsOnlyTheNewPostFromTheFrameItsRouteChanges() = runDesktopComposeUiTest(412, 915) {
    var shown by mutableStateOf(left)
    setContent {
      SankakuTheme {
        Box(Modifier.testTag(shown.id))
        PostScreen(Route.Post(shown.id, shown.md5, originTags = emptyList()), touch = true)
      }
    }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { picturesShown() == listOf(left) }

    mainClock.autoAdvance = false
    runOnUiThread { shown = landedOn }
    val framesAfterTheSwap = List(FRAMES) {
      mainClock.advanceTimeByFrame()
      picturesShown().takeIf { routeIsOn(landedOn) }
    }.filterNotNull()

    assertEquals(listOf(listOf(landedOn)), framesAfterTheSwap.distinct())
  }

  private fun ComposeUiTest.routeIsOn(post: PostDto) =
    onAllNodesWithTag(post.id).fetchSemanticsNodes().isNotEmpty()

  private fun ComposeUiTest.picturesShown() = listOf(left, landedOn).filter {
    onAllNodesWithContentDescription(pictureDescription(it)).fetchSemanticsNodes().isNotEmpty()
  }

  private fun picture(name: String) = PostDto(
    id = name,
    md5 = "md5-$name",
    rating = "s",
    status = "active",
    fileType = "image/png",
    fileWidth = 300,
    fileHeight = 400,
    tags = listOf(TagDto(id = "tag-$name", name = name, type = 4)),
  )

  private companion object {
    const val FRAMES = 10
  }
}
