package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.BooksPlace
import dev.marzahn.sankaku.data.GridPlace
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.queue.QueueKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class TabsFormatOnlyExpandsTest {
  private val newer = """
    {
      "version": 2,
      "activeIndex": 1,
      "session": "sess-2",
      "tabs": [
        {
          "id": "s1",
          "routes": [
            { "type": "dev.marzahn.sankaku.Route.Grid", "tags": ["artist_a"], "at": "p10", "addedLater": 1 },
            {
              "type": "dev.marzahn.sankaku.Route.Post", "id": "p10", "md5": "m10", "originTags": ["artist_a"],
              "label": "Post 10", "rating": "s", "addedLater": 1
            }
          ],
          "block": "s0",
          "place": { "post": "p10", "cursor": "c10", "page": 2, "time": 1700000100, "index": 7, "addedLater": 1 },
          "kind": "source",
          "touched": 1762000000,
          "addedIn": "sess-1",
          "keptAt": 1762000001,
          "closedSource": ["artist_z"],
          "title": "Monochrome",
          "mosaic": [{ "md5": "m11", "rating": "q", "addedLater": 1 }],
          "posts": 42,
          "gridTouched": true,
          "openedFrom": "k1",
          "refines": ["landscape"],
          "preview": {
            "thumbs": [{ "md5": "m12", "rating": "e", "addedLater": 1 }],
            "about": 300, "loaded": 40, "ended": true, "g": true, "addedLater": 1
          },
          "foundOn": { "search": ["artist_y"], "way": "Post", "at": 1762000002, "addedLater": 1 },
          "later": true,
          "addedLater": 1
        },
        {
          "id": "f1",
          "routes": [{ "type": "dev.marzahn.sankaku.Route.Grid", "tags": ["feed:following"], "addedLater": 1 }],
          "kind": "feed",
          "addedLater": 1
        },
        {
          "id": "k1",
          "routes": [
            { "type": "dev.marzahn.sankaku.Route.Post", "id": "p1", "md5": null, "originTags": [], "addedLater": 1 }
          ],
          "kind": "post",
          "addedLater": 1
        },
        {
          "id": "k2",
          "routes": [
            {
              "type": "dev.marzahn.sankaku.Route.Book", "id": "b1", "title": "Book 1", "cover": "m20",
              "rating": "s", "addedLater": 1
            }
          ],
          "kind": "book",
          "addedLater": 1
        },
        {
          "id": "o1",
          "routes": [
            { "type": "dev.marzahn.sankaku.Route.Books", "tags": ["artist_b"], "addedLater": 1 },
            {
              "type": "dev.marzahn.sankaku.Route.BookSeries", "id": "bs1", "title": "Series 1",
              "tags": ["artist_c"], "addedLater": 1
            }
          ],
          "kind": "other",
          "addedLater": 1
        },
        {
          "id": "s2",
          "routes": [{ "type": "dev.marzahn.sankaku.Route.Books", "tags": ["artist_g"], "addedLater": 1 }],
          "kind": "source",
          "booksPlace": { "item": "book-b50", "page": 3, "addedLater": 1 },
          "addedLater": 1
        }
      ],
      "faded": [
        {
          "at": 1762000003,
          "tabs": [
            {
              "id": "x1",
              "routes": [{ "type": "dev.marzahn.sankaku.Route.Grid", "tags": ["artist_x"], "addedLater": 1 }],
              "addedLater": 1
            }
          ],
          "addedLater": 1
        }
      ],
      "returns": { "s1": "k1" },
      "jumps": [{ "to": "k1", "from": "s1", "moved": true, "step": "k2", "addedLater": 1 }],
      "closed": [
        {
          "at": 1762000004,
          "members": [
            {
              "index": 2,
              "routes": [{ "type": "dev.marzahn.sankaku.Route.Grid", "tags": ["artist_d"], "addedLater": 1 }],
              "id": "c1",
              "block": "c0",
              "addedIn": "sess-1",
              "place": { "post": "p30", "addedLater": 1 },
              "keptAt": 1762000005,
              "closedSource": ["artist_e"],
              "title": "Blue Sky",
              "gridTouched": true,
              "mosaic": [{ "md5": "m30", "addedLater": 1 }],
              "posts": 9,
              "openedFrom": "s1",
              "refines": ["night"],
              "preview": { "thumbs": [], "loaded": 5, "addedLater": 1 },
              "foundOn": { "search": ["artist_f"], "at": 1762000006, "addedLater": 1 },
              "wayBack": "k2",
              "later": true,
              "addedLater": 1
            }
          ],
          "active": 1,
          "cleared": true,
          "keptStay": 3,
          "handedOver": { "to": "s1", "from": "c1", "moved": true, "step": "k1", "addedLater": 1 },
          "addedLater": 1
        }
      ],
      "addedLater": 1
    }
  """

  private val tabs = listOf(
    SavedTab(
      id = "s1",
      routes = listOf(
        Route.Grid(listOf("artist_a"), at = "p10"),
        Route.Post("p10", "m10", listOf("artist_a"), "Post 10", "s"),
      ),
      block = "s0",
      place = GridPlace("p10", "c10", page = 2, time = 1_700_000_100, index = 7),
      kind = QueueKind.Source,
      touched = 1_762_000_000,
      addedIn = "sess-1",
      keptAt = 1_762_000_001,
      closedSource = listOf("artist_z"),
      title = "Monochrome",
      mosaic = listOf(QueueThumb("m11", "q")),
      posts = 42,
      gridTouched = true,
      openedFrom = "k1",
      refines = listOf("landscape"),
      preview = SourcePreview(listOf(QueueThumb("m12", "e")), about = 300, loaded = 40, ended = true, g = true),
      foundOn = FoundOn(listOf("artist_y"), FindWay.Post, at = 1_762_000_002),
      later = true,
    ),
    SavedTab("f1", listOf(Route.Grid(listOf("feed:following"))), kind = QueueKind.Feed),
    SavedTab("k1", listOf(Route.Post("p1", null, emptyList())), kind = QueueKind.KeptPost),
    SavedTab("k2", listOf(Route.Book("b1", "Book 1", "m20", "s")), kind = QueueKind.KeptBook),
    SavedTab(
      "o1",
      listOf(Route.Books(listOf("artist_b")), Route.BookSeries("bs1", "Series 1", listOf("artist_c"))),
      kind = QueueKind.Other,
    ),
    SavedTab(
      "s2",
      listOf(Route.Books(listOf("artist_g"))),
      kind = QueueKind.Source,
      booksPlace = BooksPlace("book-b50", page = 3),
    ),
  )

  private val recentlyClosed = SavedClosed(
    at = 1_762_000_004,
    members = listOf(
      SavedClosedMember(
        index = 2,
        routes = listOf(Route.Grid(listOf("artist_d"))),
        id = "c1",
        block = "c0",
        addedIn = "sess-1",
        place = GridPlace("p30"),
        keptAt = 1_762_000_005,
        closedSource = listOf("artist_e"),
        title = "Blue Sky",
        gridTouched = true,
        mosaic = listOf(QueueThumb("m30")),
        posts = 9,
        openedFrom = "s1",
        refines = listOf("night"),
        preview = SourcePreview(emptyList(), loaded = 5),
        foundOn = FoundOn(listOf("artist_f"), FindWay.Grid, at = 1_762_000_006),
        wayBack = "k2",
        later = true,
      ),
    ),
    active = 1,
    cleared = true,
    keptStay = 3,
    handedOver = SavedJump(to = "s1", from = "c1", moved = true, step = "k1"),
  )

  @Test
  fun aQueueFromANewerBuildIsReadWholeWithRecentlyClosed() {
    val file = InMemoryTextFile(newer)
    val broken = InMemoryTextFile()
    val store = FileTabStateStore(file, broken = broken)

    val loaded = assertNotNull(store.load())

    assertNull(broken.read())
    assertEquals(
      SavedTabs(
        version = 2,
        activeIndex = 1,
        session = "sess-2",
        tabs = tabs,
        faded = listOf(SavedFaded(1_762_000_003, listOf(SavedTab("x1", listOf(Route.Grid(listOf("artist_x"))))))),
        returns = mapOf("s1" to "k1"),
        jumps = listOf(SavedJump(to = "k1", from = "s1", moved = true, step = "k2")),
        closed = listOf(recentlyClosed),
      ),
      loaded,
    )

    store.save(loaded)
    assertEquals(
      Json.parseToJsonElement(newer).withoutAdditions(),
      Json.parseToJsonElement(assertNotNull(file.read())),
    )
  }

  private fun JsonElement.withoutAdditions(): JsonElement = when (this) {
    is JsonObject -> JsonObject(minus("addedLater").mapValues { it.value.withoutAdditions() })
    is JsonArray -> JsonArray(map { it.withoutAdditions() })
    is JsonPrimitive -> this
  }
}
