package dev.marzahn.sankaku.features.post

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.testing.composeWithoutUi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VideoOpeningTest {
  private val player = FailingPlayback()
  private val post = PostDto(id = "1", md5 = "abc", rating = "g", status = "active", fileType = "video/mp4")
  private var url by mutableStateOf(FIRST_LINK)
  private lateinit var opening: VideoOpening
  private val reported = mutableListOf<String>()
  private val held = mutableListOf<Held>()

  private var onPage by mutableStateOf(true)
  private var drawn = false

  private fun TestScope.showVideo() = composeWithoutUi {
    if (!onPage) return@composeWithoutUi
    opening = rememberVideoOpening(
      player,
      post,
      url,
      play = true,
      volume = 1f,
      restored = { null },
      onPicture = {
        drawn = it
        if (it) reported += url
      },
    )
    if (opening.playerHoldsThisVideo) held += Held(shown = url, inPlayer = player.opens.last())
  }

  @Test
  fun aVideoThatFailedOpensAgainOnlyOnRetry() = runTest {
    val video = showVideo()
    assertTrue(opening.failedOn(url))
    assertEquals(listOf(FIRST_LINK), player.opens)

    video.change { opening.retry() }
    assertEquals(listOf(FIRST_LINK, FIRST_LINK), player.opens)
  }

  @Test
  fun aNewerLinkOpensOnceAfterAFailureAndResumesThere() = runTest {
    val video = showVideo()
    video.change {
      player.position = 0.5f
      opening.retry()
    }

    player.failNext = false
    video.change { url = NEWER_LINK }

    assertFalse(opening.failedOn(url))
    assertEquals(listOf(FIRST_LINK, FIRST_LINK, NEWER_LINK), player.opens)
    assertEquals(listOf(0.5f), player.seeks)
  }

  @Test
  fun aNewerLinkForAVideoThatPlaysOpensNothing() = runTest {
    player.failNext = false
    val video = showVideo()

    video.change { url = NEWER_LINK }

    assertEquals(listOf(FIRST_LINK), player.opens)
  }

  @Test
  fun aVideoInAPlayerThatShowedAnotherWaitsForItsOwnFirstFrame() = runTest {
    player.failNext = false
    val video = showVideo()
    video.change { player.firstFrameShown = true }

    video.change { url = OTHER_VIDEO }
    assertEquals(listOf(FIRST_LINK), reported)

    video.change { player.firstFrameShown = true }
    assertEquals(listOf(FIRST_LINK, OTHER_VIDEO), reported)
  }

  @Test
  fun aVideoBackOnThePageHasNoPictureUntilItsNewPlayerDrawsOne() = runTest {
    player.failNext = false
    val video = showVideo()
    video.change { player.firstFrameShown = true }
    assertTrue(drawn)

    video.change { onPage = false }
    assertFalse(drawn, "a video that left the page still counts as drawn")

    video.change { onPage = true }
    assertFalse(drawn, "a video that came back counts as drawn before its first frame")

    video.change { player.firstFrameShown = true }
    assertTrue(drawn)
  }

  @Test
  fun aVideoNeverTakesThePlayerWhileItStillHoldsTheOneBefore() = runTest {
    player.failNext = false
    val video = showVideo()
    video.change { player.hasMedia = true }

    video.change { url = OTHER_VIDEO }

    assertEquals(listOf(Held(FIRST_LINK, FIRST_LINK), Held(OTHER_VIDEO, OTHER_VIDEO)), held.distinct())
  }

  private data class Held(val shown: String, val inPlayer: String)

  private companion object {
    const val FIRST_LINK = "https://v.example.test/data/sample/ab/sample-abc.mp4?token=t"
    const val NEWER_LINK = "https://v.example.test/data/sample/ab/sample-abc.mp4?token=t2"
    const val OTHER_VIDEO = "https://v.example.test/data/sample/de/sample-def.mp4?token=t"
  }
}
