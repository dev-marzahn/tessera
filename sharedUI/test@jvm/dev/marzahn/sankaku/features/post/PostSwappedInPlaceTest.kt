package dev.marzahn.sankaku.features.post

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.testing.ResumedLifecycle
import dev.marzahn.sankaku.testing.runCompositionWithoutUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class PostSwappedInPlaceTest {
  private val left = loaded("left")
  private val landedOn = loaded("landed-on")

  @BeforeTest
  fun setMain() = Dispatchers.setMain(StandardTestDispatcher())

  @AfterTest
  fun resetMain() = Dispatchers.resetMain()

  @Test
  fun noFrameAfterASwipeShowsThePostLeft() = runCompositionWithoutUi {
    var state by mutableStateOf(MutableStateFlow(left))
    val frames = mutableListOf<PostUiState>()
    val lifecycle = ResumedLifecycle()
    setContent {
      CompositionLocalProvider(LocalLifecycleOwner provides lifecycle) {
        val shown = currentPostState(state)
        SideEffect { frames += shown }
      }
    }
    frames.clear()

    change { state = MutableStateFlow(landedOn) }

    assertEquals(listOf(landedOn), frames.distinct())
  }

  private fun loaded(id: String): PostUiState =
    PostUiState.Loaded(PostDto(id = id, md5 = id, rating = "s", status = "active"))
}
