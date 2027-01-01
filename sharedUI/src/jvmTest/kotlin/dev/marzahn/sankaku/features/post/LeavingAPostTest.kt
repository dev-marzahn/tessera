package dev.marzahn.sankaku.features.post

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.queue.SeenStore
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class LeavingAPostTest {
  private val post = PostDto(id = "p1", md5 = "aa11", rating = "g", status = "active")

  private fun seenAfterLeaving(decided: Boolean): Boolean {
    val seen = SeenStore(InMemoryTextFile())
    runComposeUiTest {
      var shown by mutableStateOf(true)
      setContent {
        if (shown) {
          val viewing = rememberViewing(post, isDecided = { decided }, seen = seen)
          SideEffect { viewing.loaded(post.id) }
        }
      }
      waitForIdle()
      shown = false
      waitForIdle()
    }
    return seen.isSeen(post.id)
  }

  @Test
  fun aPostIsSeenOnceTheUserMovesOnAndNotWhileItWaitsForThemToComeBack() {
    assertEquals(listOf(true, false), listOf(true, false).map(::seenAfterLeaving))
  }
}
