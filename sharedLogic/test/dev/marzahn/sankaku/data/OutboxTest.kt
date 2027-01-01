package dev.marzahn.sankaku.data

import dev.marzahn.sankaku.data.PendingChange.Favourite
import dev.marzahn.sankaku.data.PendingChange.Follow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OutboxTest {
  private val file = InMemoryTextFile()
  private val outbox = Outbox(file, broken = InMemoryTextFile()) { "42" }

  private fun changesAtTheNextStart(file: TextFile) =
    Outbox(file, broken = InMemoryTextFile()) { "42" }.changes.value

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

  @Test
  fun aDamagedOutboxIsKeptBesideTheOneWithTheNextChange() = runTest {
    val damaged = InMemoryTextFile(DAMAGED)
    val broken = InMemoryTextFile()

    Outbox(damaged, broken) { "42" }.add(favourite("p1", on = true))

    assertEquals(DAMAGED, broken.read())
    assertEquals(listOf<PendingChange>(favourite("p1", on = true)), changesAtTheNextStart(damaged))
  }

  @Test
  fun aDamagedOutboxIsOverwrittenOnlyOnceItsCopyIsWritten() = runTest {
    val damaged = InMemoryTextFile(DAMAGED)
    val broken = FileOnAFullDisk()
    val outbox = Outbox(damaged, broken) { "42" }

    outbox.add(favourite("p1", on = true))
    assertEquals(DAMAGED, damaged.read())
    outbox.add(favourite("p1", on = false))
    assertEquals(DAMAGED, damaged.read())

    broken.full = false
    outbox.add(favourite("p2", on = true))
    assertEquals(DAMAGED, broken.read())
    assertEquals(listOf<PendingChange>(favourite("p2", on = true)), changesAtTheNextStart(damaged))
  }

  private companion object {
    const val DAMAGED = """{"version":1,"owner":"42","changes":[{"type":"favourite","postId":"p9""""
  }
}
