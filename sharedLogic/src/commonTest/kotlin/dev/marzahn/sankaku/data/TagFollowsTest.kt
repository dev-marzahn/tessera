package dev.marzahn.sankaku.data

import dev.marzahn.sankaku.Harness
import dev.marzahn.sankaku.api.dto.TagDto
import dev.marzahn.sankaku.json
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TagFollowsTest {
  private val tag = TagDto(name = "Blue Hair", tagName = "blue_hair", id = "t1")

  @Test
  fun aTagFollowedHereIsListedFirstBeforeSankakusListHasIt() = runTest {
    val h = Harness { json("""{ "success": true }""") }
    val follows = TagFollows(h.tags, FollowChanges())
    val listed = listOf(TagDto(name = "Tree", tagName = "tree", id = "t9", isFollowing = true))

    follows.toggle(tag).getOrThrow()

    assertEquals(listOf("t1", "t9"), follows.withChanges(listed).map { it.id })
    assertEquals(listOf("t1", "t9"), follows.withChanges(listOf(tag.copy(isFollowing = true)) + listed).map { it.id })
  }

  @Test
  fun anUnfollowOfATagNotFollowedCountsAsDone() = runTest {
    val h = Harness {
      json(
        """{"success":false,"code":"snackbar__server-error_not-found","error":"user__not-follow-content"}""",
        HttpStatusCode.NotFound,
      )
    }
    val follows = TagFollows(h.tags, FollowChanges())

    assertTrue(follows.toggle(tag.copy(isFollowing = true)).isSuccess)
    assertFalse(follows.isFollowing(tag.copy(isFollowing = true)))
  }

  @Test
  fun signingInOrOutForgetsTheTagsChangedHere() = runTest {
    val h = Harness { json("""{ "success": true }""") }
    val follows = TagFollows(h.tags, FollowChanges())
    follows.toggle(tag).getOrThrow()

    follows.clear()

    assertEquals(emptyList(), follows.withChanges(emptyList()))
  }
}
