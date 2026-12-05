package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.Feed
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.time.Clock
import kotlin.time.Instant

class SearchPlacementTest {
  private val now = Instant.parse("2026-12-05T12:00:00Z")
  private val clock = object : Clock {
    override fun now() = now
  }

  private fun tab(
    id: String,
    vararg routes: Route,
    block: TabId? = null,
    closedSource: List<String>? = null,
    gridTouched: Boolean = false,
  ) = TabState(
    id = TabId(id),
    routes = routes.toList(),
    block = block,
    closedSource = closedSource,
    gridTouched = gridTouched,
  )

  private fun grid(vararg tags: String) = Route.Grid(tags.toList())

  private fun post(id: String) = Route.Post(id, "m$id", emptyList(), label = id)

  private fun book(id: String) = Route.Book(id, "Book $id", cover = "c$id", rating = "s")

  private fun placer(
    queue: List<TabState>,
    pinnedFeeds: List<Feed> = emptyList(),
    returns: Map<TabId, TabId> = emptyMap(),
  ) = SearchPlacer({ queue }, { pinnedFeeds }, returns, clock)

  @Test
  fun inFrontPlacesBeforeTheActiveBlockWithRefinesAndFoundOn() {
    val other = tab("other", grid("other"))
    val blue = tab("blue", grid("blue"), gridTouched = true)
    val post1 = tab("p1", post("1"), block = blue.id)
    val post2 = tab("p2", post("2"), block = blue.id)
    val placer = placer(listOf(other, blue, post1, post2))

    val fromPost = placer.inFront(post2, grid("red"), fromItem = true)
    assertEquals(1, fromPost.at)
    assertNull(fromPost.taken)
    assertEquals(post2.id, fromPost.wayBack)
    assertEquals(Arrival.Opened, fromPost.arrival)
    assertEquals(post2.id, fromPost.openedFrom)
    assertNull(fromPost.refines)
    assertEquals(FoundOn(listOf("blue"), FindWay.Post, now.epochSeconds), fromPost.foundOn)

    val refined = placer.inFront(blue, grid("blue", "sky"), fromItem = true)
    assertEquals(1, refined.at)
    assertEquals(listOf("blue"), refined.refines)
    assertEquals(FoundOn(listOf("blue"), FindWay.Grid, now.epochSeconds), refined.foundOn)

    val typed = placer.inFront(blue, grid("red"), fromItem = true, typed = true)
    assertNull(typed.refines)
    assertNull(typed.foundOn)

    val browse = placer.inFront(post2, grid(), fromItem = false)
    assertEquals(1, browse.at)
    assertEquals(Arrival.GoTo, browse.arrival)
    assertNull(browse.openedFrom)
    assertNull(browse.refines)
    assertNull(browse.foundOn)
    assertEquals(post2.id, browse.wayBack)
  }

  @Test
  fun inFrontTakesBackAClosedBlockAndKeepsItsWayBack() {
    val origin = tab("origin", grid("origin"))
    val active = tab("active", grid("active"), gridTouched = true)
    val closedHead = TabId("closed-red")
    val closedPost1 = tab("cp1", post("1"), block = closedHead, closedSource = listOf("red"))
    val closedPost2 = tab("cp2", post("2"), block = closedHead, closedSource = listOf("red"))
    val queue = listOf(origin, active, closedPost1, closedPost2)

    val withWayBack = placer(queue, returns = mapOf(closedHead to origin.id))
      .inFront(active, grid("red", "order:newest"), fromItem = true)
    val taken = assertNotNull(withWayBack.taken)
    assertEquals(2, taken.at)
    assertEquals(listOf(closedPost1, closedPost2), taken.posts)
    assertEquals(closedHead, taken.from)
    assertEquals(2, withWayBack.at)
    assertEquals(origin.id, withWayBack.wayBack)

    val withoutWayBack = placer(queue, returns = mapOf(closedHead to TabId("gone")))
      .inFront(active, grid("red"), fromItem = true)
    assertEquals(2, withoutWayBack.at)
    assertEquals(active.id, withoutWayBack.wayBack)
  }

  @Test
  fun gridPlacementRecognisesOpenSourceAlreadyThereInFrontAndInTab() {
    val browse = tab("browse", grid())
    val blue = tab("blue", grid("blue"))
    val touched = tab("green", grid("green"), gridTouched = true)
    val feed = tab("following", grid(Feed.Following.tag))
    val placer = placer(listOf(browse, blue, touched, feed), pinnedFeeds = listOf(Feed.Following))

    assertSame(SearchPlacement.AlreadyThere, placer.placement(blue, grid("blue", "order:newest")))
    val atSource = assertIs<SearchPlacement.AtSource>(placer.placement(touched, grid("blue")))
    assertSame(blue, atSource.source)
    assertSame(SearchPlacement.InTab, placer.placement(blue, grid("red")))
    assertSame(SearchPlacement.InFront, placer.placement(touched, grid("red")))
    assertSame(SearchPlacement.InFront, placer.placement(feed, grid("red")))
  }

  @Test
  fun booksPlacementHandlesSameTabSourcePopPushAndOtherSource() {
    val maid = Route.Books(listOf("maid"))
    val maidNewest = Route.Books(listOf("maid", "order:date"))
    val other = Route.Books(listOf("other"))
    val booksTab = tab("books", maid, maidNewest)
    val otherTab = tab("other", other)
    val placer = placer(listOf(booksTab, otherTab))

    assertSame(BooksPlacement.AlreadyThere, placer.books(booksTab, maidNewest))
    assertSame(BooksPlacement.PopTo, placer.books(booksTab, maid))

    val maidPopular = Route.Books(listOf("maid", "order:popularity"))
    assertSame(BooksPlacement.Push, placer.books(booksTab, maidPopular))

    val atSource = assertIs<BooksPlacement.AtSource>(placer.books(booksTab, other))
    assertSame(otherTab, atSource.source)
  }

  @Test
  fun booksPlacementPushesInEmptyBooksTabOrOpensInFront() {
    val booksTab = tab("books", Route.Books(listOf("maid")))
    val gridTab = tab("grid", grid("blue"), gridTouched = true)
    val nextBooks = Route.Books(listOf("cat"))

    assertSame(BooksPlacement.Push, placer(listOf(booksTab, gridTab)).books(booksTab, nextBooks))

    val keptBook = tab("kb1", book("1"), block = booksTab.id)
    val inFrontWithKept = assertIs<BooksPlacement.InFront>(
      placer(listOf(gridTab, booksTab, keptBook)).books(booksTab, nextBooks),
    )
    assertEquals(1, inFrontWithKept.plan.at)
    assertEquals(nextBooks, inFrontWithKept.plan.route)
    assertEquals(Arrival.Opened, inFrontWithKept.plan.arrival)
    assertEquals(booksTab.id, inFrontWithKept.plan.openedFrom)
    assertEquals(booksTab.id, inFrontWithKept.plan.wayBack)

    val closedBookHead = TabId("closed-cat")
    val closedBook = tab("cb1", book("2"), block = closedBookHead, closedSource = sourceSearch(nextBooks))
    val inFrontTakingClosed = assertIs<BooksPlacement.InFront>(
      placer(listOf(booksTab, gridTab, closedBook)).books(booksTab, nextBooks),
    )
    val taken = assertNotNull(inFrontTakingClosed.plan.taken)
    assertEquals(2, taken.at)
    assertEquals(listOf(closedBook), taken.posts)
    assertEquals(2, inFrontTakingClosed.plan.at)

    val fromGrid = assertIs<BooksPlacement.InFront>(
      placer(listOf(booksTab, gridTab)).books(gridTab, nextBooks),
    )
    assertEquals(1, fromGrid.plan.at)
    assertEquals(gridTab.id, fromGrid.plan.openedFrom)
  }
}
