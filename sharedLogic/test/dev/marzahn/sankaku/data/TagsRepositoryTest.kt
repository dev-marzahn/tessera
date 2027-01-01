package dev.marzahn.sankaku.data

import dev.marzahn.sankaku.Fixtures
import dev.marzahn.sankaku.Harness
import dev.marzahn.sankaku.html
import dev.marzahn.sankaku.json
import dev.marzahn.sankaku.api.dto.TagDto
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class TagsRepositoryTest {
  private val h = Harness { request ->
    json(Fixtures.autocomplete(excluded = request.url.parameters["tag"]!!.startsWith("-")))
  }
  private val repo = TagsRepository(h.tags)

  @Test
  fun backspacingToAnEarlierPrefixDoesNotRefetch() = runTest {
    repo.suggest("bl")
    repo.suggest("blu")
    val again = repo.suggest("bl")

    assertEquals(2, h.requests.size)
    assertEquals(listOf("blue_hair", "blue_hat"), again.map { it.tagName })
  }

  @Test
  fun anExcludedPrefixKeepsTheDashOnTheSearchName() = runTest {
    val found = repo.suggest("-blu")

    assertEquals(listOf("-blue_hair", "-blue_hat"), found.map { it.tagName })
    assertEquals("-blu", h.requests.single().url.parameters["tag"])
    assertEquals(setOf("blue_hair", "blue_hat"), repo.known.value.keys)
  }

  @Test
  fun learntTagsSurviveARestart() = runTest {
    val file = InMemoryTextFile()
    TagsRepository(h.tags, file).suggest("blu")

    val restarted = TagsRepository(h.tags, file)

    assertEquals("Blue Hair", restarted.known.value["blue_hair"]?.displayName)
  }

  @Test
  fun forgettingEmptiesWhatWasLearntAndTheFile() = runTest {
    val file = InMemoryTextFile()
    val learning = TagsRepository(h.tags, file)
    learning.suggest("blu")

    learning.forget()

    assertTrue(learning.known.value.isEmpty())
    assertTrue(TagsRepository(h.tags, file).known.value.isEmpty())
    val before = h.requests.size
    learning.suggest("blu")
    assertEquals(before + 1, h.requests.size)
  }

  @Test
  fun aTagTheApiAnsweredWithoutIsUnknownUntilLearnt() = runTest {
    repo.lookUp(listOf("blue_hair", "-Nothing_Like_It", "rating:s", "x"))

    assertEquals(setOf("nothing_like_it"), repo.unknown.value)

    repo.learnFromPosts(
      listOf(TagDto(name = "Nothing Like It", tagName = "nothing_like_it", postCount = 1)),
    )

    assertEquals(emptySet(), repo.unknown.value)
  }

  @Test
  fun aCancelledLookUpEndsWithoutTouchingTheTagsAfterIt() = runTest {
    val hanging = HangingOnce("second_tag")
    val lookingUp = launch { hanging.repo.lookUp(THREE_TAGS) }
    hanging.reached.await()

    lookingUp.cancelAndJoin()

    assertEquals(listOf("first_tag", "second_tag"), hanging.askedFor())
    assertEquals(setOf("first_tag"), hanging.repo.unknown.value)

    hanging.repo.lookUp(listOf("third_tag"))

    assertEquals(listOf("first_tag", "second_tag", "third_tag"), hanging.askedFor())
  }

  @Test
  fun tagsACancelledLookUpDidNotReachAreLookedUpWhenAskedForAgain() = runTest {
    val hanging = HangingOnce("second_tag")
    val lookingUp = launch { hanging.repo.lookUp(THREE_TAGS) }
    hanging.reached.await()
    lookingUp.cancel()

    hanging.repo.lookUp(THREE_TAGS)

    assertEquals(listOf("first_tag", "second_tag", "second_tag", "third_tag"), hanging.askedFor())
    assertEquals(THREE_TAGS.toSet(), hanging.repo.unknown.value)
  }

  @Test
  fun aRefusedTagIsPassedOverAndNotAskedForAgain() = runTest {
    val refusing = Harness { request ->
      if (request.url.parameters["tag"] == "second_tag") html(HttpStatusCode.Forbidden) else json("[]")
    }
    val tags = TagsRepository(refusing.tags)

    tags.lookUp(THREE_TAGS)
    tags.lookUp(THREE_TAGS)

    assertEquals(THREE_TAGS, refusing.requests.map { it.url.parameters["tag"] })
    assertEquals(setOf("first_tag", "third_tag"), tags.unknown.value)
  }

  @Test
  fun anAnsweredTagDoesNotWaitForAnotherLookUpsRequest() = runTest {
    val hanging = HangingOnce("second_tag")
    val lookingUp = launch { hanging.repo.lookUp(THREE_TAGS) }
    hanging.reached.await()

    withTimeout(1.seconds) { hanging.repo.lookUp(listOf("first_tag")) }

    lookingUp.cancelAndJoin()
  }

  @Test
  fun aTagRefusedAfterForgettingIsAskedForAgain() = runTest {
    val hanging = HangingOnce("first_tag")
    val lookingUp = launch { hanging.repo.lookUp(listOf("first_tag")) }
    hanging.reached.await()

    hanging.repo.forget()
    hanging.refused.complete(Unit)
    lookingUp.join()
    hanging.repo.lookUp(listOf("first_tag"))

    assertEquals(listOf("first_tag", "first_tag"), hanging.askedFor())
  }

  private class HangingOnce(tag: String) {
    val reached = CompletableDeferred<Unit>()
    val refused = CompletableDeferred<Unit>()
    private val harness = Harness { request ->
      if (request.url.parameters["tag"] == tag && reached.complete(Unit)) {
        refused.await()
        html(HttpStatusCode.Forbidden)
      } else {
        json("[]")
      }
    }
    val repo = TagsRepository(harness.tags)

    fun askedFor() = harness.requests.map { it.url.parameters["tag"] }
  }

  private companion object {
    val THREE_TAGS = listOf("first_tag", "second_tag", "third_tag")
  }
}
