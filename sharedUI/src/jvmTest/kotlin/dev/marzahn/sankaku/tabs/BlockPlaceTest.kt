package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.Feed
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.ui.components.CountPillText
import dev.marzahn.sankaku.ui.components.ShortSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BlockPlaceTest {
  private val tabs = TabsController()

  private fun post(id: String) = Route.Post(id, md5 = null, originTags = emptyList(), label = id, rating = "s")

  init {
    tabs.open(Route.Grid(listOf("landscape")), background = false)
    tabs.openInBlock(listOf(post("p1")))
    tabs.openInBlock(listOf(post("p2")))
    tabs.openInBlock(listOf(post("p3")))
    tabs.open(Route.Grid(listOf("cat")), background = true)
  }

  private fun all() = tabs.tabs.value

  private fun place(title: String) = all().let { tabs -> blockPlace(tabs, tabs.indexOfFirst { it.title == title }) }

  @Test
  fun aKeptPostIsCountedAmongItsBlocksKeptPosts() {
    assertEquals(listOf("Browse", "Landscape", "p1", "p2", "p3", "Cat"), all().map { it.title })
    assertEquals(BlockPlace.Kept("Landscape", 1, 3, QueueKind.KeptPost, KeptProgress(0, 3)), place("p1"))
    assertEquals(BlockPlace.Kept("Landscape", 3, 3, QueueKind.KeptPost, KeptProgress(0, 3)), place("p3"))
    assertEquals(true, (place("p3") as BlockPlace.Kept).last)
  }

  @Test
  fun aSourceWithKeptPostsSaysHowManyFollowAndOneWithoutHasNoPlace() {
    assertEquals(BlockPlace.Head("Landscape", 3), place("Landscape"))
    assertNull(place("Cat"))
    assertNull(place("Browse"))
  }

  @Test
  fun aClosedSourcesKeptPostsAreNamedByIt() {
    tabs.close(all().single { it.title == "Landscape" }.id)

    assertEquals(BlockPlace.Kept("Landscape", 2, 3, QueueKind.KeptPost, KeptProgress(0, 3), closed = true), place("p2"))
    assertEquals("Landscape, closed, 2 of 3. Open the queue", pillText(place("p2"), 3, 5, feed = null, card = null).spoken)
  }

  @Test
  fun aFeedHeadsItsKeptPostsAsASourceDoes() {
    val feeds = TabsController()
    feeds.pinFeeds(listOf(Feed.Following))
    feeds.activate(feeds.tabs.value.single { it.title == "Following" }.id)
    feeds.openInBlock(listOf(post("f1")))
    val list = feeds.tabs.value

    val feedIndex = list.indexOfFirst { it.title == "Following" }
    assertEquals(BlockPlace.Head("Following", 1), blockPlace(list, feedIndex))
    assertEquals(
      "Queue, feed Following, after 1 item, 1 kept item follows",
      queueItemDescription(countedPosition(list, feedIndex), countedItems(list), list[feedIndex], null, blockPlace(list, feedIndex)),
    )
    assertEquals(BlockPlace.Kept("Following", 1, 1, QueueKind.KeptPost, KeptProgress(0, 1)), blockPlace(list, list.indexOfFirst { it.title == "f1" }))
  }

  @Test
  fun thePillShowsTheBlocksPlaceAndQueueItems() {
    assertEquals(
      CountPillText("Landscape", "2 of 3", "Landscape, 2 of 3. Open the queue", progress = 0f),
      pillText(place("p2"), position = 4, count = 6, feed = null, card = null),
    )
    assertEquals(
      CountPillText("Landscape", "3 kept", "Queue, Landscape, 3 kept items follow, item 2 of 6"),
      pillText(place("Landscape"), position = 2, count = 6, feed = null, card = null),
    )
    assertEquals(CountPillText(null, "6 / 6", "Queue, item 6 of 6"), pillText(null, 6, 6, feed = null, card = null))
    assertEquals(CountPillText(null, "Following", "Queue, Following, after 6 items"), pillText(null, 6, 6, feed = "Following", card = null))
  }

  @Test
  fun aBlockNamedBySeveralTagsHasAShortFormForThePill() {
    tabs.open(Route.Grid(listOf("order:popularity", "lighthouse", "starry_sky")), background = false)
    tabs.openInBlock(listOf(post("l1")))
    val short = ShortSource("Lighthouse", 1)

    assertEquals("Lighthouse Starry Sky", place("l1")?.source)
    assertEquals(short, pillText(place("l1"), 1, 8, feed = null, card = null).short)
    assertEquals(short, pillText(place("Lighthouse Starry Sky"), 1, 8, feed = null, card = null).short)
    tabs.close(all().single { it.title == "Lighthouse Starry Sky" }.id)
    assertEquals(short, pillText(place("l1"), 1, 8, feed = null, card = null).short)
    assertEquals(null, pillText(place("p1"), 1, 8, feed = null, card = null).short)
    assertEquals(ShortSource("Books · Lighthouse", 1), shortTitle(Route.Books(listOf("lighthouse", "night"))))
    assertEquals(ShortSource("Found on Lighthouse", 1), shortTitle(Route.Grid(listOf("lighthouse", "night")), prefix = "Found on "))
  }

  @Test
  fun onABlocksLastItemThePillSaysWhereMovingOnGoes() {
    val last = place("p3")

    assertEquals("Next: Cat", blockEndLine(last, "Cat"))
    assertEquals(
      "Landscape, 3 of 3, last, next Cat. Open the queue",
      pillText(last, 5, 6, feed = null, card = null, next = "Cat").spoken,
    )
    assertEquals("Next: End of the queue", blockEndLine(last, END_PANE))
    assertNull(blockEndLine(place("p2"), "p3"))
    assertNull(blockEndLine(place("Landscape"), "p1"))
    assertNull(blockEndLine(last, null))
  }

  @Test
  fun onACardThePillNamesItWithTheCountNotTheItemBehindIt() {
    assertEquals(CountPillText("End", "6", "Queue, end, after 6 items"), pillText(null, 6, 6, feed = "Following", card = UpNextCard.End))
    assertEquals(CountPillText("End", "6", "Queue, end, after 6 items"), pillText(place("p3"), 5, 6, feed = null, card = UpNextCard.End))
  }

  @Test
  fun aPeekOfAnotherBlockSaysWhichOneIsLeft() {
    assertEquals("Leaving Landscape", leavingLabel(place("p3")))
    assertNull(leavingLabel(place("Cat")))
  }

  @Test
  fun eachItemsPaneSaysItsPlaceInItsBlock() {
    val list = all()
    fun describe(title: String, next: String? = null): String {
      val index = list.indexOfFirst { it.title == title }
      val tab = list[index]
      return queueItemDescription(countedPosition(list, index), countedItems(list), tab, tabs.sourceOf(tab), blockPlace(list, index), next)
    }

    assertEquals("Queue item 4 of 6, kept post 2 of 3 from Landscape", describe("p2", next = "p3"))
    assertEquals("Queue item 5 of 6, kept post 3 of 3 from Landscape, last, next Cat", describe("p3", next = "Cat"))
    assertEquals("Queue item 2 of 6, source Landscape, 3 kept items follow", describe("Landscape"))
    assertEquals("Queue item 6 of 6, source Cat", describe("Cat"))
  }
}
