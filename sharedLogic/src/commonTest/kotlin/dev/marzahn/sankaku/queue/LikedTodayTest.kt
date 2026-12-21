package dev.marzahn.sankaku.queue

import dev.marzahn.sankaku.Harness
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.auth.InMemoryTokenStore
import dev.marzahn.sankaku.json
import dev.marzahn.sankaku.storedTokens
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZoneContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

class LikedTodayTest {
  private val now = Instant.parse("2026-11-14T22:50:00Z")
  private val clock = object : Clock {
    override fun now() = now
  }
  private val berlin = TimeZoneContext.System.get("Europe/Berlin")
  private val today = TodayStore(InMemoryTextFile(), clock, { berlin })

  private fun headings(vararg ids: String, tags: List<String> = listOf("fav:someone"), me: String? = "someone") =
    LikedToday.headings(tags, me, ids.toList(), today.counts().liked, today::isLiked)

  @Test
  fun itAppliesToTheOwnFavouritesInTheirOwnOrder() {
    assertTrue(LikedToday.applies(listOf("fav:someone"), "someone"))
    assertTrue(LikedToday.applies(listOf("fav:SomeOne", "rating:s", "scenery"), "someone"))
    assertFalse(LikedToday.applies(listOf("fav:someone", "order:popularity"), "someone"))
    assertFalse(LikedToday.applies(listOf("-fav:someone"), "someone"))
    assertFalse(LikedToday.applies(listOf("fav:someone_else"), "someone"))
    assertFalse(LikedToday.applies(listOf("fav:someone"), me = null))
    assertFalse(LikedToday.applies(listOf("scenery"), "someone"))
  }

  @Test
  fun aNarrowerSearchHasTheHeadingsWithoutTheDaysCount() {
    today.liked("p1", on = true)
    today.liked("p2", on = true)

    assertEquals(
      listOf(PlacedHeading(0, FeedHeading.LikedToday(null)), PlacedHeading(1, FeedHeading.Earlier)),
      headings("p1", "old1", tags = listOf("fav:someone", "scenery")),
    )
    assertEquals(FeedHeading.LikedToday(2), headings("p2", "p1", tags = listOf("rating:s", "fav:someone"))[0].heading)
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun signingOutForgetsTodaysLikes() = runTest {
    val harness = Harness(store = InMemoryTokenStore(storedTokens())) { json("{}") }
    today.clearLikedOnSignOut(harness.session, backgroundScope)
    harness.session.restore()
    runCurrent()
    today.liked("p1", on = true)
    assertTrue(today.isLiked("p1"))

    harness.session.signOut()
    runCurrent()

    assertFalse(today.isLiked("p1"))
    assertEquals(0, today.counts().liked)
  }
}
