package dev.marzahn.sankaku.data

import dev.marzahn.sankaku.api.dto.PostDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PostStateStoreTest {
  private fun post(id: String) = PostDto(
    id = id,
    md5 = "md5-$id",
    rating = "s",
    status = "active",
    fileType = "image/jpeg",
    previewUrl = "https://example.invalid/preview/$id",
    sampleUrl = "https://example.invalid/sample/$id",
    fileUrl = "https://example.invalid/file/$id",
    voteCount = 1,
    totalScore = 5,
  )

  @Test
  fun favouritedAndVotedOverridesSurviveEviction() {
    val store = PostStateStore()
    val favGen = store.beginToggle("fav-1", value = true, favCount = 10)
    store.setFavourite("fav-1", value = true, favCount = 10, inFlight = false, generation = favGen)
    val voteGen = store.beginVote("vote-1", VoteState(userVote = 4, voteCount = 2, totalScore = 9))
    store.setVote("vote-1", VoteState(userVote = 4, voteCount = 2, totalScore = 9), generation = voteGen, inFlight = false)
    store.beginToggle("inflight-1", value = true, favCount = 3)

    repeat(300) { i ->
      val item = post("cached-$i")
      store.setUrls(item)
      store.setServerVote(item)
    }

    val overrides = store.overrides.value
    assertEquals(true, overrides["fav-1"]?.isFavourited)
    assertEquals(10, overrides["fav-1"]?.favCount)
    assertEquals(4, overrides["vote-1"]?.vote?.userVote)
    assertEquals(true, overrides["inflight-1"]?.inFlight)
    assertEquals(3 + PostStateStore.MAX_CACHED, overrides.size)
  }

  @Test
  fun nonUserOverridesStayAtOrBelowBoundAfterThreeHundredPosts() {
    val store = PostStateStore()

    repeat(300) { i ->
      val item = post("p-$i")
      store.setUrls(item)
      store.setServerVote(item)
    }

    val overrides = store.overrides.value
    assertEquals(PostStateStore.MAX_CACHED, overrides.size)
    assertNull(overrides["p-0"])
    assertNotNull(overrides["p-299"])
  }

  @Test
  fun revisitingACachedPostRefreshesItsRecency() {
    val store = PostStateStore(maxCached = 3)
    store.setUrls(post("p-1"))
    store.setUrls(post("p-2"))
    store.setUrls(post("p-3"))
    store.setUrls(post("p-1"))
    store.setUrls(post("p-4"))

    val overrides = store.overrides.value
    assertEquals(3, overrides.size)
    assertTrue("p-1" in overrides)
    assertFalse("p-2" in overrides)
    assertTrue("p-3" in overrides)
    assertTrue("p-4" in overrides)
  }

  @Test
  fun concurrentWritersKeepNonPinnedOverridesWithinBound() = runBlocking {
    val store = PostStateStore(maxCached = 5)
    coroutineScope {
      repeat(4) { worker ->
        launch(Dispatchers.Default) {
          repeat(500) { i ->
            store.setUrls(post("w$worker-$i"))
            if (i % 10 == 0) store.beginToggle("pinned-$worker", value = true, favCount = i)
          }
        }
      }
    }
    val nonPinned = store.overrides.value.values.count {
      it.isFavourited == null && !it.inFlight && it.generation == 0L && !it.voteInFlight && it.voteGeneration == 0L
    }
    assertTrue(nonPinned <= 5, "expected at most 5 non-pinned overrides, got $nonPinned")
  }

  @Test
  fun noOpMutationsDoNotCopyOverridesMap() {
    val store = PostStateStore()
    val initial = store.overrides.value
    store.clear()
    assertSame(initial, store.overrides.value)

    val item = post("p-1")
    store.setUrls(item)
    store.beginVote("p-2", VoteState(userVote = 5, voteCount = 2, totalScore = 10))
    val snapshot = store.overrides.value

    store.setVote("missing", VoteState(userVote = 1, voteCount = 1, totalScore = 1), generation = 1)
    assertSame(snapshot, store.overrides.value)

    store.setVote("p-2", VoteState(userVote = 1, voteCount = 1, totalScore = 1), generation = 999)
    assertSame(snapshot, store.overrides.value)

    store.setFavourite("missing", value = true, favCount = 1, inFlight = false, generation = 1)
    assertSame(snapshot, store.overrides.value)

    store.setServerVote(post("p-2"))
    assertSame(snapshot, store.overrides.value)

    store.setUrls(item)
    assertSame(snapshot, store.overrides.value)

    store.restorePending(emptyList())
    assertSame(snapshot, store.overrides.value)

    store.takeListed(listOf(post("unlisted")), snapshot)
    assertSame(snapshot, store.overrides.value)

    store.takeListed(listOf(item), snapshot)
    assertSame(snapshot, store.overrides.value)
  }
}
