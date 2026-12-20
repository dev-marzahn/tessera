package dev.marzahn.sankaku.data

import dev.marzahn.sankaku.data.PendingChange.Favourite
import dev.marzahn.sankaku.data.PendingChange.Follow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertTrue

class OutboxTest {
  private val file = InMemoryTextFile()
  private val outbox = Outbox(file) { "42" }

  private fun favourite(id: String, on: Boolean, was: Boolean = !on) =
    Favourite(id, on, if (on) 8 else 7, was, if (was) 8 else 7)

  @Test
  fun aFavouriteThenAnUnfavouriteCancelOut() = runTest {
    outbox.add(favourite("p1", on = true))
    outbox.add(favourite("p1", on = false))

    assertTrue(outbox.changes.value.isEmpty())
  }

  @Test
  fun aFollowThenAnUnfollowCancelOut() = runTest {
    outbox.add(Follow("t1", "Blue Hair", "blue_hair", following = true))
    outbox.add(Follow("t1", "Blue Hair", "blue_hair", following = false))

    assertTrue(outbox.changes.value.isEmpty())
  }
}
