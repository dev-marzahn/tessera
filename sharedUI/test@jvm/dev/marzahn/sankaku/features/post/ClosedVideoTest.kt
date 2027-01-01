package dev.marzahn.sankaku.features.post

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.testing.runCompositionWithoutUi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ClosedVideoTest {
  @Test
  fun aPlayerIsReleasedOnceItsVideoLeaves() = runCompositionWithoutUi {
    val players = FakeVideoPlayers()
    var video by mutableStateOf<String?>("1")
    setContent {
      CompositionLocalProvider(LocalVideoPlayback provides players.playback) {
        video?.let { key(it) { rememberVideoPlayback() } }
      }
    }

    change { video = "2" }
    assertEquals(2, players.all.size)
    assertEquals(listOf(players.all.last()), players.live)

    change { video = null }
    assertEquals(emptyList(), players.live)
  }

  @Test
  fun idlePlayersAreDestroyedOnceTheQueueLeavesTheScreen() = runCompositionWithoutUi {
    val destroyed = mutableListOf<String>()
    val pool = VideoPlayerPool(
      maxIdle = 1,
      create = { "player" },
      reset = {},
      destroy = { destroyed += it },
      scheduleDrain = { drain ->
        drain()
        DrainCancel {}
      },
    )
    var queueShown by mutableStateOf(true)
    setContent {
      CompositionLocalProvider(LocalVideoPlayerPoolHold provides pool) { if (queueShown) BindVideoPlayerPool() }
    }
    pool.returnPlayer(pool.acquire())
    assertEquals(emptyList(), destroyed)

    change { queueShown = false }

    assertEquals(listOf("player"), destroyed)
  }

  @Test
  fun aVideoThatLeftForgetsThePlaceItWasRestoredAt() {
    val keys = VideoKeys(PlayerPreferences(InMemoryTextFile()))
    val player = FakeVideoPlayback()
    keys.restored = VideoPlace("1", at = 0.4f, paused = true)
    keys.register(player, postId = "1")

    keys.unregister(player)

    assertNull(keys.restoredPlace("1"))
  }
}
