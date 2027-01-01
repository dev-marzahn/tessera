package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.testing.TestClock
import dev.marzahn.sankaku.ui.components.PlaceText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

private class Walker(at: String, vararg blocks: Pair<String, List<String>>, rules: MoveRules = MoveRules.Path) {
  private val clock = TestClock()
  val tabs = TabsController(RecordingTabStateStore(queueOf(blocks.toList(), at)), clock = clock, moveRules = rules)
  private val navigator = TabsNavigator(tabs)
  private val undo = ClosedTabUndo(tabs)
  val deck = SortDeck(tabs, undo)
  val finds = BlockFinds(tabs, deck)
  val upNext = noUpNext(tabs, deck = deck, finds = finds)

  private fun queueOf(blocks: List<Pair<String, List<String>>>, at: String): SavedTabs {
    val items = blocks.flatMap { (source, posts) ->
      listOf(SavedTab(source, listOf(Route.Grid(listOf(source))))) +
        posts.map { SavedTab(it, listOf(keptPost(it)), block = source, keptAt = clock.now().epochSeconds) }
    }
    return SavedTabs(items.indexOfFirst { it.id == at }, items)
  }

  private fun item(name: String): TabState = tabs.tabs.value.single {
    when (val top = it.top) {
      is Route.Post -> top.id == name
      is Route.Grid -> top.tags == listOf(name)
      else -> false
    }
  }

  fun startsUnseen(posts: List<String>, at: String) = tabs.startUnseenRun(posts.map { item(it).id }, item(at).id)

  private fun usesTheGridShown() {
    (tabs.activeTab.top as? Route.Grid)?.let(tabs.activeTab::markTouched)
  }

  fun opens(tag: String) {
    usesTheGridShown()
    navigator.goTo(Route.Grid(listOf(tag)))
  }

  fun opensAlone(post: String) = navigator.goTo(keptPost(post))

  fun opensForLater(tag: String) {
    clock.advanceBy(1.seconds)
    navigator.openInNewTab(Route.Grid(listOf(tag)))
  }

  fun keeps(vararg posts: String) {
    usesTheGridShown()
    for (post in posts) {
      clock.advanceBy(1.seconds)
      navigator.openInNewTab(keptPost(post))
    }
  }

  fun chooses(name: String) = tabs.activate(item(name).id)

  fun closes(name: String) = tabs.close(item(name).id)

  fun swipesOnTo(name: String) {
    upNext.forward()
    assertEquals(item(name), tabs.activeTab)
  }

  fun swipesBackTo(name: String) {
    upNext.back()
    assertEquals(item(name), tabs.activeTab)
  }

  private fun words() = assertNotNull(tabs.findWords(upNext))

  private fun PlaceText.shown() = listOfNotNull(name, figures).joinToString(" · ")

  val pill: List<String>?
    get() = words().pill(if (upNext.sortGoneInto != null) BACK_TO_SORT else OPEN_QUEUE)?.let { text ->
      val find = assertNotNull(text.find)
      val base = listOfNotNull(text.source, text.figures).joinToString(" · ")
      listOf(listOfNotNull("${find.depth}", find.place, base).joinToString(" | "), text.spoken)
    }

  val line: String? get() = words().line?.shown()

  val spokenNext: String get() = words().nextSpoken

  val edgeOn: String? get() = edge(forward = true)

  val edgeBack: String? get() = edge(forward = false)

  val paneTitle: String? get() = words().paneTitle(tabs.activeTab)

  val cardsEdgeBack: String? get() = words().backToPrevious?.shown()

  private fun edge(forward: Boolean) =
    words().edgeTo(assertNotNull(tabs.neighbour(forward)), outside = PlaceText(OUTSIDE))?.shown()
}

private const val OUTSIDE = "as outside a find"

class FindWordsTest {
  private val posts = (1..48).map { "u$it" }

  private fun unseen(at: String = "u3") =
    Walker(at, "landscape" to posts.take(12), "harbour" to posts.drop(12)).apply { startsUnseen(posts, at) }

  private fun plain(at: String) = Walker(at, "landscape" to posts.take(8))

  private fun inSailboat() = unseen().apply {
    opens("sailboat")
    keeps("s1", "s2")
  }

  private fun Walker.reads(pill: String, spoken: String) = assertEquals(listOf(pill, spoken), this.pill)

  @Test
  fun aSearchCountsWhatIsKeptThereAndNamesTheItemThatWaits() {
    val user = unseen()
    user.opens("sailboat")
    user.reads("1 | Unseen · 3 of 48", "Sailboat. Then back to Unseen, 3 of 48. Open the queue")
    assertNull(user.line)
    assertEquals("Back to Unseen · 3 of 48", user.edgeBack)

    user.keeps("s1", "s2")
    user.reads("1 | 2 kept | Unseen · 3 of 48", "Sailboat, 2 kept. Then back to Unseen, 3 of 48. Open the queue")
    assertNull(user.line)
    assertNull(user.edgeOn)

    user.closes("s2")
    user.reads("1 | 2 kept | Unseen · 3 of 48", "Sailboat, 2 kept. Then back to Unseen, 3 of 48. Open the queue")
  }

  @Test
  fun aPostKeptThereSaysItsPlaceAndThenWhatWaits() {
    val user = inSailboat()
    user.swipesOnTo("s1")
    user.reads("1 | 1 of 2 | Unseen · 3 of 48", "Sailboat, 1 of 2. Then back to Unseen, 3 of 48. Open the queue")
    assertNull(user.line)
    assertNull(user.edgeOn)
    assertNull(user.edgeBack)
    assertEquals("Queue item 2 of 53, kept post 1 of 2 from Sailboat, then back to Unseen, 3 of 48", user.paneTitle)

    user.swipesOnTo("s2")
    assertEquals("Next: Unseen · 3 of 48", user.line)
    assertEquals("", user.spokenNext)
    assertEquals("Back to Unseen · 3 of 48", user.edgeOn)
  }

  @Test
  fun aFindInAFindNamesEveryLevelTheWayBackPasses() {
    val user = inSailboat()
    user.swipesOnTo("s1")
    user.swipesOnTo("s2")
    user.opens("gingerbolt")
    user.keeps("g1")
    user.swipesOnTo("g1")
    user.reads(
      "2 | 1 of 1 | Unseen · 3 of 48",
      "Gingerbolt, 1 of 1. Then back to Sailboat, then Unseen, 3 of 48. Open the queue",
    )
    assertEquals("Next: Sailboat · 2 of 2", user.line)
    assertEquals("Back to Sailboat · 2 of 2", user.edgeOn)
  }

  @Test
  fun aPostOpenedAloneIsNamedByItsTitle() {
    val user = unseen()
    user.opensAlone("bay")
    user.reads("1 | Unseen · 3 of 48", "bay. Then back to Unseen, 3 of 48. Open the queue")
  }

  @Test
  fun aPostKeptWithoutOpeningItIsNamedByItsTitle() {
    val user = unseen()
    user.keeps("bay")
    assertEquals("Next: 1 found here", user.line)
    assertEquals("Found here", user.edgeOn)

    user.swipesOnTo("bay")
    user.reads("1 | Unseen · 3 of 48", "bay. Then back to Unseen, 3 of 48. Open the queue")
  }

  @Test
  fun aFindWithFindsOfItsOwnCountsThem() {
    val user = inSailboat()
    user.swipesOnTo("s1")
    user.swipesOnTo("s2")
    user.keeps("gull")
    user.reads(
      "1 | 2 of 2 | Unseen · 3 of 48",
      "Sailboat, 2 of 2, next 1 found here. Then back to Unseen, 3 of 48. Open the queue",
    )
    assertEquals("Next: 1 found here", user.line)
    assertEquals(
      "Queue item 3 of 54, kept post 2 of 2 from Sailboat, next 1 found here, then back to Unseen, 3 of 48",
      user.paneTitle,
    )
  }

  @Test
  fun theItemThatHasFindsCountsThemAndNamesOneGoneThrough() {
    val user = inSailboat()
    user.chooses("u3")
    assertNull(user.pill)
    assertEquals("Next: 2 found here", user.line)
    assertEquals(", next 2 found here", user.spokenNext)
    assertEquals("Found here · 1 of 2", user.edgeOn)
  }

  @Test
  fun aFindGoneThroughIsNamedAfterASwipeBack() {
    val user = unseen()
    user.opens("sailboat")
    user.swipesOnTo("u3")
    user.swipesBackTo("sailboat")
    user.swipesBackTo("u3")
    assertEquals("Next: Sailboat", user.line)
    assertEquals("Found here", user.edgeOn)
  }

  @Test
  fun findsKeptAfterASwipeBackCountWithThoseStillToCome() {
    val user = unseen()
    user.keeps("bay", "gull")
    user.swipesOnTo("bay")
    user.swipesBackTo("u3")
    user.keeps("kite")
    assertEquals("Next: 2 found here", user.line)
    assertEquals(", next 2 found here", user.spokenNext)
    listOf("kite", "u3", "bay", "gull").forEach(user::swipesOnTo)
  }

  @Test
  fun aFindOfAClosedItemNamesTheItemThePathGoesOnTo() {
    val user = Walker("landscape", "landscape" to emptyList(), "harbour" to emptyList(), "third" to emptyList())
    user.opens("sailboat")
    user.keeps("s1")
    user.closes("landscape")
    user.reads("1 | 1 kept | item 3 of 4", "Sailboat, 1 kept. Then on with item 3 of 4. Open the queue")

    user.swipesOnTo("s1")
    assertEquals("Next: item 3 of 4", user.line)
    assertEquals("On to item 3 of 4", user.edgeOn)
    user.swipesOnTo("harbour")
  }

  @Test
  fun aFindOfAClosedLastItemNamesTheBaseItemBeforeIt() {
    val user = plain(at = "u8")
    user.opens("sailboat")
    user.keeps("s1")
    user.closes("u8")
    user.reads(
      "1 | 1 kept | Landscape · 7 of 7",
      "Sailboat, 1 kept. Then the end of the queue. Open the queue",
    )
  }

  @Test
  fun aFindWithNoItemOfTheQueueLeftReadsAsAnyItem() {
    val user = Walker("landscape", "landscape" to emptyList())
    user.opens("sailboat")
    user.closes("landscape")
    assertNull(user.pill)
    assertEquals("Next: End of the queue", user.line)
  }

  @Test
  fun aSwipeBackPastAClosedItemNeverSaysItGoesOn() {
    val user = unseen()
    user.opens("sailboat")
    user.keeps("s1")
    user.closes("u3")
    assertEquals("Back to Unseen · 2 of 48", user.edgeBack)

    user.swipesOnTo("s1")
    user.swipesOnTo("u4")
    assertEquals("Found earlier · 1 of 1", user.edgeBack)
  }

  @Test
  fun anotherFindOfTheSameItemIsNamed() {
    val user = unseen()
    user.keeps("bay", "gull")
    user.swipesOnTo("bay")
    assertEquals("Next: gull", user.line)
    assertEquals("Next find", user.edgeOn)

    user.swipesOnTo("gull")
    assertEquals("Next find", user.edgeBack)
  }

  @Test
  fun anotherFindOfTheSameItemThatHasAPlaceSaysIt() {
    val user = unseen()
    user.keeps("bay")
    user.opens("sailboat")
    user.keeps("s1")
    user.chooses("u3")
    user.swipesOnTo("bay")
    assertEquals("Next: Sailboat · 1 of 1", user.line)
    assertEquals("Next find · 1 of 1", user.edgeOn)
  }

  @Test
  fun findsLeftBehindOnDifferentItemsFollowEachOther() {
    val user = unseen()
    user.keeps("bay")
    user.chooses("u5")
    user.keeps("gull")
    user.chooses("u48")
    assertEquals("Next: 2 found earlier", user.line)
    assertEquals("Found earlier", user.edgeOn)

    user.swipesOnTo("bay")
    assertEquals("Next: gull", user.line)
    assertEquals("Found earlier", user.edgeOn)
  }

  @Test
  fun aLaterSearchThatWaitedForASearchGoneInto() {
    val user = unseen()
    user.opens("sailboat")
    user.keeps("s1")
    user.opensForLater("stormglass")
    user.swipesOnTo("s1")
    assertEquals("Next: Stormglass", user.line)
    assertEquals(", next Stormglass", user.spokenNext)
    assertEquals("Opened for later", user.edgeOn)

    user.swipesOnTo("stormglass")
    user.reads(
      "1 | Unseen · 3 of 48",
      "Stormglass, opened for later. Then back to Unseen, 3 of 48. Open the queue",
    )
    assertEquals("Back to Unseen · 3 of 48", user.edgeOn)

    user.keeps("g1", "g2")
    assertEquals(
      "Stormglass, opened for later, 2 kept. Then back to Unseen, 3 of 48. Open the queue",
      user.pill?.last(),
    )
    user.swipesOnTo("g1")
    user.reads("1 | 1 of 2 | Unseen · 3 of 48", "Stormglass, 1 of 2. Then back to Unseen, 3 of 48. Open the queue")
  }

  @Test
  fun aLaterSearchThatWaitedForASourceOfTheRun() {
    val user = unseen(at = "u12")
    user.opensForLater("stormglass")
    assertEquals("Next: Stormglass", user.line)
    assertEquals("Opened for later", user.edgeOn)

    user.swipesOnTo("stormglass")
    user.reads(
      "1 | Unseen · 12 of 48",
      "Stormglass, opened for later. Then on with Unseen, after 12 of 48. Open the queue",
    )
    assertEquals("Next: Unseen · 13 of 48", user.line)
    assertEquals("On to Unseen · 13 of 48", user.edgeOn)

    user.keeps("g1", "g2")
    user.swipesOnTo("g1")
    user.reads(
      "1 | 1 of 2 | Unseen · 12 of 48",
      "Stormglass, 1 of 2. Then on with Unseen, after 12 of 48. Open the queue",
    )
  }

  @Test
  fun aFindLeftBehindInARunComesBeforeItsEnd() {
    val user = inSailboat()
    user.chooses("u48")
    assertEquals("Next: 2 found earlier", user.line)
    assertEquals("Found earlier · 1 of 2", user.edgeOn)

    user.swipesOnTo("s1")
    user.reads(
      "1 | 1 of 2 | Unseen · 48 of 48",
      "Sailboat, 1 of 2. Then the end of the unseen posts. Open the queue",
    )
    user.swipesOnTo("s2")
    assertEquals("Next: End of the unseen posts", user.line)
  }

  @Test
  fun aFindLeftBehindInTheQueueComesBeforeItsEnd() {
    val user = plain(at = "u3")
    user.opens("sailboat")
    user.keeps("s1", "s2")
    user.chooses("u8")
    user.swipesOnTo("s1")
    user.reads("1 | 1 of 2 | Landscape · 8 of 8", "Sailboat, 1 of 2. Then the end of the queue. Open the queue")
    user.swipesOnTo("s2")
    assertEquals("Next: End of the queue", user.line)
  }

  @Test
  fun aFindLeftBehindInASourceGoneIntoFromSortComesBeforeSort() {
    val user = Walker("other", "other" to emptyList(), "landscape" to posts.take(8), "next" to emptyList())
    user.deck.start()
    while (user.deck.card?.title != "Landscape") user.deck.later()
    user.deck.goIn()
    user.chooses("u3")
    user.opens("sailboat")
    user.keeps("s1", "s2")
    user.chooses("u8")
    user.swipesOnTo("s1")
    user.reads("1 | 1 of 2 | Landscape · 8 of 8", "Sailboat, 1 of 2. Then Sort. Back to Sort")
    user.swipesOnTo("s2")
    assertEquals("Next: Sort", user.line)
  }

  @Test
  fun aBaseItemOnItsOwnIsNamedByItsPlaceInTheQueue() {
    val user = Walker("landscape", "landscape" to emptyList(), "harbour" to emptyList())
    user.opens("sailboat")
    user.reads("1 | item 2 of 3", "Sailboat. Then back to item 2 of 3. Open the queue")
  }

  @Test
  fun whatTheQueueBringsUpAsItsOwnReadsAsOutsideAFind() {
    val user = plain(at = "landscape")
    user.keeps("new")
    user.swipesOnTo("new")
    assertNull(user.pill)
    assertNull(user.paneTitle)
    assertEquals(OUTSIDE, user.edgeOn)
    assertEquals("", user.spokenNext)
  }

  @Test
  fun onTheDesktopThereAreNoWordsForFinds() {
    val user = Walker("u3", "landscape" to posts.take(8), rules = MoveRules.WayBack)
    assertNull(user.tabs.findWords(user.upNext))
  }

  private fun onTheFindsCard() = plain(at = "landscape").apply {
    opensForLater("stormglass")
    chooses("u8")
    swipesOnTo("stormglass")
    assertIs<UpNextCard.Found>(upNext.card)
  }

  @Test
  fun aSwipeBackOnTheFindsCardShowsTheItemJustLeft() {
    val user = onTheFindsCard()
    assertEquals("Back to Landscape · 8 of 8", user.cardsEdgeBack)

    user.swipesBackTo("u8")

    assertNull(user.upNext.card)
  }

  @Test
  fun aSwipeOnOrAStepKeyOnTheFindsCardShowsTheItemUnderIt() {
    for (stepOn in listOf<UpNextState.() -> Unit>({ forward() }, { cycle(forward = true) })) {
      val user = onTheFindsCard()
      assertEquals("Stormglass", user.upNext.ahead().title)

      user.upNext.stepOn()

      assertNull(user.upNext.card)
      assertEquals("Stormglass", user.tabs.activeTab.title)
    }
  }

  @Test
  fun theFindsCardOffersNoWayBackWhenNoItemIsBeforeIt() {
    val user = Walker("sky", "sky" to emptyList(), "harbour" to emptyList())
    user.opensForLater("stormglass")
    user.closes("sky")
    assertIs<UpNextCard.Found>(user.upNext.card)
    assertNull(user.upNext.behind())
  }
}
