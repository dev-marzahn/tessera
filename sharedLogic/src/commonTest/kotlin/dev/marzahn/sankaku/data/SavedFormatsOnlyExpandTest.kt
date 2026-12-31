package dev.marzahn.sankaku.data

import dev.marzahn.sankaku.FixedClock
import dev.marzahn.sankaku.Harness
import dev.marzahn.sankaku.NOW
import dev.marzahn.sankaku.api.BooksApi
import dev.marzahn.sankaku.api.Feed
import dev.marzahn.sankaku.api.dto.BookDto
import dev.marzahn.sankaku.api.dto.ReadingDto
import dev.marzahn.sankaku.queue.FeedGap
import dev.marzahn.sankaku.queue.FeedMark
import dev.marzahn.sankaku.queue.FeedMarks
import dev.marzahn.sankaku.queue.FeedMarksStore
import dev.marzahn.sankaku.queue.FeedReached
import dev.marzahn.sankaku.queue.KeptPost
import dev.marzahn.sankaku.queue.KeptPostStore
import dev.marzahn.sankaku.queue.SeenPost
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.queue.TimeSpan
import dev.marzahn.sankaku.queue.TodayCounts
import dev.marzahn.sankaku.queue.TodayStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class SavedFormatsOnlyExpandTest {
  private val following = FeedMarks(
    top = FeedMark("p9", 1_793_000_900, "c9", 2),
    gap = FeedGap(
      stop = FeedMark("p7", 1_793_000_700, "c7", 3),
      until = FeedMark("p4", 1_793_000_400, "c4", 4),
      left = 12,
      since = 1_793_000_950,
      offered = true,
      read = 6,
      readEnd = FeedMark("p5", 1_793_000_500, "c5", 5),
    ),
    at = 1_793_001_000,
    reached = FeedReached(
      posts = mapOf("p9" to 1_793_000_900, "p8" to 1_793_000_800),
      spans = listOf(TimeSpan(1_793_000_800, 1_793_000_900, 1_793_001_000, "all")),
    ),
  )

  @Test
  fun seenHistoryFromANewerBuildIsReadWhole() {
    val longAgo = NOW - 95.days
    val prunedAnHourAgo = NOW - 1.hours
    val hash = "0123456789abcdef".repeat(4)
    val newer = """
      {
        "version": 1,
        "pruned": ${prunedAnHourAgo.epochSeconds},
        "posts": [
          { "i": "p1", "m": "${"a".repeat(32)}", "t": ${longAgo.epochSeconds}, "addedLater": 1 },
          { "i": "p2", "m": "${"b".repeat(32)}", "t": ${NOW.epochSeconds}, "addedLater": 1 }
        ],
        "pictures": [{ "i": "p3", "h": "$hash", "p": "p0", "c": 1792000000, "addedLater": 1 }],
        "addedLater": 1
      }
    """
    val file = InMemoryTextFile(newer)
    val store = SeenStore(file, FixedClock)

    assertEquals(
      listOf(SeenPost("p1", "a".repeat(32), longAgo), SeenPost("p2", "b".repeat(32), NOW)),
      store.posts,
    )
    assertEquals(
      HashedPost("p3", assertNotNull(PreviewHash.decode(hash)), "p0", Instant.fromEpochSeconds(1_792_000_000)),
      store.picture("p3"),
    )

    store.record("p2", "b".repeat(32))
    assertOnlyTheAdditionsAreGone(newer, file)
  }

  @Test
  fun unsentChangesFromANewerBuildAreReadWhole() = runTest {
    val newer = """
      {
        "version": 1,
        "owner": "42",
        "changes": [
          {
            "type": "favourite", "postId": "p1", "favourited": true, "favCount": 8,
            "wasFavourited": false, "wasFavCount": 7, "addedLater": 1
          },
          {
            "type": "vote", "postId": "p2",
            "vote": { "userVote": 5, "voteCount": 11, "totalScore": 50, "addedLater": 1 },
            "was": { "userVote": 3, "voteCount": 10, "totalScore": 48, "addedLater": 1 },
            "addedLater": 1
          },
          {
            "type": "follow", "tagId": "t1", "name": "Blue Hair", "tagName": "blue_hair",
            "following": true, "addedLater": 1
          }
        ],
        "addedLater": 1
      }
    """
    val file = InMemoryTextFile(newer)
    val outbox = Outbox(file, broken = InMemoryTextFile()) { "42" }

    assertEquals("42", outbox.owner)
    assertEquals(
      listOf(
        PendingChange.Favourite("p1", favourited = true, favCount = 8, wasFavourited = false, wasFavCount = 7),
        PendingChange.Vote("p2", vote = VoteState(5, 11, 50), was = VoteState(3, 10, 48)),
        PendingChange.Follow("t1", "Blue Hair", "blue_hair", following = true),
      ),
      outbox.changes.value,
    )

    val passing = PendingChange.Follow("t2", "Red Hair", "red_hair", following = true)
    outbox.add(passing)
    outbox.remove(passing)
    assertOnlyTheAdditionsAreGone(newer, file)
  }

  @Test
  fun feedMarksFromANewerBuildAreReadWhole() {
    val newer = """
      {
        "version": 1,
        "feeds": {
          "feed:following": {
            "top": { "post": "p9", "time": 1793000900, "cursor": "c9", "page": 2, "addedLater": 1 },
            "gap": {
              "stop": { "post": "p7", "time": 1793000700, "cursor": "c7", "page": 3, "addedLater": 1 },
              "until": { "post": "p4", "time": 1793000400, "cursor": "c4", "page": 4, "addedLater": 1 },
              "left": 12,
              "since": 1793000950,
              "offered": true,
              "read": 6,
              "readEnd": { "post": "p5", "time": 1793000500, "cursor": "c5", "page": 5, "addedLater": 1 },
              "addedLater": 1
            },
            "at": 1793001000,
            "reached": {
              "posts": { "p9": 1793000900, "p8": 1793000800 },
              "spans": [
                { "from": 1793000800, "to": 1793000900, "read": 1793001000, "context": "all", "addedLater": 1 }
              ],
              "addedLater": 1
            },
            "addedLater": 1
          },
          "feed:for-you": {
            "top": { "post": "f1", "time": 1793000100, "addedLater": 1 },
            "at": ${NOW.epochSeconds},
            "addedLater": 1
          }
        },
        "addedLater": 1
      }
    """
    val file = InMemoryTextFile(newer)
    val store = FeedMarksStore(file, FixedClock)

    assertEquals(following, store.get(Feed.Following))
    assertEquals(FeedMarks(FeedMark("f1", 1_793_000_100), at = NOW.epochSeconds), store.get(Feed.ForYou))

    store.set(Feed.Following, following.copy(gap = null))
    store.set(Feed.Following, following)
    assertOnlyTheAdditionsAreGone(newer, file)
  }

  @Test
  fun bookPlacesFromANewerBuildAreReadWhole() = runTest {
    val newer = """
      {
        "version": 1,
        "books": [{ "i": "b1", "s": 4, "p": 5, "n": 10, "addedLater": 1 }],
        "read": [{ "i": "b2", "s": 6, "addedLater": 1 }],
        "unsent": [{ "i": "b3", "s": 8, "p": 9, "n": 30, "a": "42", "addedLater": 1 }],
        "addedLater": 1
      }
    """
    val file = InMemoryTextFile(newer)
    val h = Harness { error("no requests") }
    val broken = InMemoryTextFile()
    val progress = ReadingProgress(BooksApi(h.mainClient), h.session, h.connectivity, file, backgroundScope, broken)
    val finishedHere = BookDto(id = "b2", postCount = 20, reading = ReadingDto(currentPage = 7, sequence = 6))

    assertEquals(SavedReading(4, 5, 10, finished = false), progress.savedOf(BookDto(id = "b1"), signedIn = false))
    assertEquals(SavedReading(6, 7, 20, finished = true), progress.savedOf(finishedHere, signedIn = true))
    assertEquals(SavedReading(8, 9, 30, finished = false), progress.savedOf(BookDto(id = "b3"), signedIn = true))

    progress.save("b1", BookPlace(sequence = 4, page = 5, pages = 10))
    runCurrent()
    assertOnlyTheAdditionsAreGone(newer, file)
  }

  @Test
  fun todaysActivityFromANewerBuildIsReadWhole() {
    val newer = """
      {
        "version": 1,
        "day": "2026-10-29",
        "found": ["artist_a"],
        "done": ["artist_b", "artist_c"],
        "liked": ["p1", "p2", "p3"],
        "dropped": ["p4", "p5", "p6", "book:b1"],
        "addedLater": 1
      }
    """
    val file = InMemoryTextFile(newer)
    val today = TodayStore(file, FixedClock, { TimeZone.UTC })

    assertEquals(TodayCounts(found = 1, done = 2, liked = 3, dropped = 4), today.counts())
    assertEquals(setOf("p1", "p2", "p3"), today.likedPosts())

    today.liked("p7", on = true)
    today.liked("p7", on = false)
    assertOnlyTheAdditionsAreGone(newer, file)
  }

  @Test
  fun keptPostsFromANewerBuildAreReadWhole() = runTest {
    val newer = """
      {
        "tags": ["artist_a", "blue_hair", "sky"],
        "posts": [
          { "id": "p1", "rating": "s", "tags": [0, 1], "type": "video", "addedLater": 1 },
          { "id": "p2", "rating": "q", "tags": [0, 2], "type": "gif", "addedLater": 1 },
          { "id": "p3", "rating": "e", "tags": [2], "type": "picture", "addedLater": 1 },
          { "id": "p4", "rating": "e", "tags": [1], "type": "flash", "addedLater": 1 },
          { "id": "p5", "rating": "s", "tags": [1], "addedLater": 1 }
        ],
        "addedLater": 1
      }
    """
    val file = InMemoryTextFile(newer)
    val store = KeptPostStore(file, backgroundScope)
    runCurrent()

    val saved = mapOf(
      "p1" to KeptPost(listOf("artist_a", "blue_hair"), "s", PostType.Video),
      "p2" to KeptPost(listOf("artist_a", "sky"), "q", PostType.Gif),
      "p3" to KeptPost(listOf("sky"), "e", PostType.Picture),
      "p4" to KeptPost(listOf("blue_hair"), "e", PostType.Flash),
      "p5" to KeptPost(listOf("blue_hair"), "s", type = null),
    )
    assertEquals(saved, store.posts.value)

    store.update(queued = saved.keys - "p5", reopenable = setOf("p5"), loaded = emptyMap())
    store.update(queued = saved.keys, reopenable = emptySet(), loaded = emptyMap())
    store.saveNow()
    assertOnlyTheAdditionsAreGone(newer, file)
  }

  private fun assertOnlyTheAdditionsAreGone(newer: String, saved: TextFile) = assertEquals(
    Json.parseToJsonElement(newer).withoutAdditions(),
    Json.parseToJsonElement(assertNotNull(saved.read())),
  )

  private fun JsonElement.withoutAdditions(): JsonElement = when (this) {
    is JsonObject -> JsonObject(minus("addedLater").mapValues { it.value.withoutAdditions() })
    is JsonArray -> JsonArray(map { it.withoutAdditions() })
    is JsonPrimitive -> this
  }
}
