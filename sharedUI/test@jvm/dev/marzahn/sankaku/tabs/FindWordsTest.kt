package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.testing.TestClock
import dev.marzahn.sankaku.ui.Tip
import dev.marzahn.sankaku.ui.Tips
import dev.marzahn.sankaku.ui.components.PlaceText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

private class Walker(at: String, vararg blocks: Pair<String, List<String>>, rules: MoveRules = MoveRules.Path) {
  private val clock = TestClock()
  val tabs = TabsController(RecordingTabStateStore(queueOf(blocks.toList(), at)), clock = clock, moveRules = rules)
  private val navigator = TabsNavigator(tabs)
  private val undo = ClosedTabUndo(tabs)
  val deck = SortDeck(tabs, undo)
  val finds = BlockFinds(tabs, deck)
  private val tips = Tips(InMemoryTextFile(), touch = true)
  private val blockOffer = BlockOffer()
  val upNext = noUpNext(tabs, deck = deck, tips = tips, finds = finds)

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
      val lead = if (find.isBaseNext) "Next: " else ""
      val base = lead + listOfNotNull(text.source, text.figures).joinToString(" · ")
      listOf(listOfNotNull("${find.depth}", find.place, base).joinToString(" | "), text.spoken)
    }

  val line: String? get() = words().line?.shown()

  val spokenNext: String get() = words().nextSpoken

  val isOnToFinds: Boolean get() = words().passesFinds

  val paneTitle: String? get() = words().paneTitle(tabs.activeTab)

  var backdrop = BarBackdrop.Page

  val overPill: OverPill get() = upNext.overPill(blockOffer, backdrop)

  val peekOn: String get() = said(overPill.barAtRest).peekOn(upNext.ahead()).shown()

  val peekBack: String? get() = peekBack(overPill.barAtRest)

  fun peekBack(seen: BarSeen): String? = upNext.behind()?.let { said(seen).peekBack(it.item).shown() }

  private fun said(seen: BarSeen): SaidByBar = upNext.saidByBar(seen, tabs.findWords(upNext))

  fun hasATipOverThePill() = assertTrue(tips.offer(Tip.TabList))

  fun isOfferedToCloseASource() = blockOffer.show(LeavingBlock.Done(TabId("left"), "Left", seen = 0))

  fun saysTheClose(seen: BarSeen = BarSeen.PillAndLine): Boolean = words().saysTheClose(seen)

  private fun PeekWords.shown(): String = listOfNotNull(kind, title).joinToString(" · ")

  fun assertABookOpenedHereReadsAsTheItem() {
    val at = tabs.queueIndex().indexOf(tabs.activeTab.id)
    val (onTheItem, onABook) = listOf(false, true).map { tabs.barWords(upNext, at, openOnly = it) }
    assertEquals(onTheItem.pill, onABook.pill)
    assertEquals(onTheItem.line, onABook.line)
  }

  val stop: Stop
    get() {
      val index = tabs.queueIndex()
      val at = index.indexOf(tabs.activeTab.id)
      val bar = tabs.barWords(upNext, at, openOnly = false)
      return Stop(
        pill = pill?.first() ?: listOfNotNull(bar.pill.source, bar.pill.figures).joinToString(" · "),
        line = bar.line?.shown(),
        peekBack = peekBack,
        peekOn = peekOn,
      )
    }
}

private data class Stop(val pill: String, val line: String?, val peekBack: String?, val peekOn: String?) {
  fun assertSaysEachPlaceOnce() {
    val base = pill.substringAfterLast(" | ").removePrefix("Next: ")
    val coming = line?.removePrefix("Next: ")
    val said = listOfNotNull(base.substringBefore(" · "), coming?.substringBefore(" · "))
    assertEquals(said.distinct(), said, "the line says the pill's place: $this")
    val itemThatWaits = UNSEEN_PLACE.matchEntire(base)?.takeIf { " | " in pill }?.let { "u${it.groupValues[1]}" }
    for (peek in listOfNotNull(peekBack, peekOn)) {
      assertTrue(said.none { it in peek }, "a peek says a place the pill or the line has: $this")
      assertFalse(itemThatWaits in peek.split(" · "), "a peek names the item the pill has: $this")
    }
  }
}

private val UNSEEN_PLACE = Regex("""Unseen · (\d+) of 48""")

class FindWordsTest {
  private val posts = (1..48).map { "u$it" }

  private fun unseen(at: String = "u3") =
    Walker(at, "landscape" to posts.take(12), "harbour" to posts.drop(12)).apply { startsUnseen(posts, at) }

  private fun plain(at: String) = Walker(at, "landscape" to posts.take(8))

  private fun inSailboat() = unseen().apply {
    opens("sailboat")
    keeps("s1", "s2")
  }

  private fun twoDeep() = inSailboat().apply {
    swipesOnTo("s1")
    swipesOnTo("s2")
    opens("gingerbolt")
    keeps("g1")
  }

  private fun Walker.reads(pill: String, spoken: String) = assertEquals(listOf(pill, spoken), this.pill)

  @Test
  fun aSearchCountsWhatIsKeptThereAndNamesTheItemThatWaits() {
    val user = unseen()
    user.opens("sailboat")
    user.reads("1 | Next: Unseen · 3 of 48", "Sailboat. Then back to Unseen, 3 of 48. Open the queue")
    assertNull(user.line)

    user.keeps("s1", "s2")
    user.reads("1 | 2 kept | Unseen · 3 of 48", "Sailboat, 2 kept. Then back to Unseen, 3 of 48. Open the queue")
    assertNull(user.line)

    user.closes("s2")
    user.reads("1 | 2 kept | Unseen · 3 of 48", "Sailboat, 2 kept. Then back to Unseen, 3 of 48. Open the queue")
  }

  @Test
  fun aPostKeptThereSaysItsPlaceAndThenWhatWaits() {
    val user = inSailboat()
    user.swipesOnTo("s1")
    user.reads("1 | 1 of 2 | Unseen · 3 of 48", "Sailboat, 1 of 2. Then back to Unseen, 3 of 48. Open the queue")
    assertNull(user.line)
    assertEquals("Queue item 2 of 53, kept post 1 of 2 from Sailboat, then back to Unseen, 3 of 48", user.paneTitle)

    user.swipesOnTo("s2")
    user.reads("1 | 2 of 2 | Next: Unseen · 3 of 48", "Sailboat, 2 of 2. Then back to Unseen, 3 of 48. Open the queue")
    assertNull(user.line)
    assertEquals("", user.spokenNext)
  }

  @Test
  fun aFindInAFindNamesEveryLevelTheWayBackPasses() {
    val user = twoDeep()
    user.swipesOnTo("g1")
    user.reads(
      "2 | 1 of 1 | Unseen · 3 of 48",
      "Gingerbolt, 1 of 1. Then back to Sailboat, then Unseen, 3 of 48. Open the queue",
    )
    assertEquals("Next: Sailboat · 2 of 2", user.line)
  }

  @Test
  fun aSearchInAFindHasTheLineBackToThatFind() {
    val user = inSailboat()
    user.swipesOnTo("s1")
    user.swipesOnTo("s2")
    user.opens("gingerbolt")
    user.reads(
      "2 | Unseen · 3 of 48",
      "Gingerbolt. Then back to Sailboat, then Unseen, 3 of 48. Open the queue",
    )
    assertEquals("Next: Sailboat · 2 of 2", user.line)
  }

  @Test
  fun aWalkThroughFindsTwoDeepNamesEachPlaceOnceOnEveryItem() {
    val user = inSailboat()
    val goingIn = mutableListOf(user.stop)
    user.swipesOnTo("s1")
    goingIn += user.stop
    user.swipesOnTo("s2")
    user.opens("gingerbolt")
    goingIn += user.stop
    user.keeps("g1")
    goingIn += user.stop
    val forward = (1..4).map {
      user.upNext.forward()
      user.stop
    }
    val back = (1..8).map {
      user.upNext.back()
      user.stop
    }
    (goingIn + forward + back).forEach(Stop::assertSaysEachPlaceOnce)
    for (way in listOf(goingIn, forward, back)) assertTrue(way.any { it.pill.startsWith("2 | ") }, "$way")
  }

  @Test
  fun aWalkThroughTheQueueNamesEachPlaceOnceOnEveryItem() {
    val user = Walker(
      "landscape",
      "landscape" to listOf("bay", "gull"),
      "cat" to emptyList(),
      "harbour" to listOf("kite"),
      "sky" to emptyList(),
    )
    val stops = listOf(
      Stop("Landscape · 2 kept", line = null, peekBack = null, peekOn = "Kept post · bay"),
      Stop("Landscape · 1 of 2", line = null, peekBack = "Source", peekOn = "Kept post · gull"),
      Stop("Landscape · 2 of 2", line = "Next: Cat", peekBack = "Kept post · bay", peekOn = "Source"),
      Stop("4 / 7", line = null, peekBack = "Kept · from Landscape · gull", peekOn = "Source · Harbour"),
      Stop("Harbour · 1 kept", line = null, peekBack = "Source · Cat", peekOn = "Kept post · kite"),
      Stop("Harbour · 1 of 1", line = "Next: Sky", peekBack = "Source", peekOn = "Source"),
      Stop("7 / 7", line = null, peekBack = "Kept · from Harbour · kite", peekOn = "End of the queue"),
    )
    stops.forEach(Stop::assertSaysEachPlaceOnce)

    for ((at, stop) in stops.withIndex()) {
      if (at > 0) user.upNext.forward()
      assertEquals(stop, user.stop)
    }
    user.upNext.forward()
    assertEquals(UpNextCard.End, user.upNext.card)
    for (stop in stops.reversed()) {
      user.upNext.back()
      assertEquals(stop, user.stop)
    }
  }

  @Test
  fun aCardTheLineNamesComesInEmpty() {
    val user = plain(at = "u8")
    assertEquals("Next: End of the queue", user.stop.line)
    assertEquals("", user.peekOn)
  }

  @Test
  fun aWalkToTheSortPageNamesItOnceOnTheLineOrOnThePage() {
    val user = Walker("landscape", "landscape" to posts.take(2), "next" to emptyList())
    user.deck.start()
    user.deck.goIn()
    val stops = mutableListOf(user.stop)
    for (post in listOf("u1", "u2")) {
      user.swipesOnTo(post)
      stops += user.stop
    }
    stops.forEach(Stop::assertSaysEachPlaceOnce)
    assertEquals(
      Stop("Landscape · 2 of 2", line = "Next: Sort", peekBack = "Kept post · u1", peekOn = ""),
      stops.last(),
    )

    user.hasATipOverThePill()
    assertEquals("Sort", user.peekOn)
  }

  @Test
  fun backFromASourcesFirstKeptPostOnlyTheKindPeeksIn() {
    val user = plain(at = "u1")
    assertEquals("Landscape · 1 of 8", user.stop.pill)
    assertEquals("Source", user.peekBack)
  }

  @Test
  fun withATipOrDoneWithInTheLinesPlaceAPeekNamesWhatComes() {
    for (takesTheLinesPlace in listOf(Walker::hasATipOverThePill, Walker::isOfferedToCloseASource)) {
      val beforeASource = Walker("u1", "landscape" to listOf("u1"), "cat" to emptyList())
      assertEquals("Source", beforeASource.peekOn)
      takesTheLinesPlace(beforeASource)
      assertEquals("Source · Cat", beforeASource.peekOn)

      val beforeTheEnd = plain(at = "u8")
      assertEquals("", beforeTheEnd.peekOn)
      takesTheLinesPlace(beforeTheEnd)
      assertEquals("End of the queue", beforeTheEnd.peekOn)
    }
  }

  @Test
  fun overAPictureAWaitingTipLeavesTheLineAndAPeekDoesNotRepeatIt() {
    val user = Walker("u1", "landscape" to listOf("u1"), "cat" to emptyList())
    user.hasATipOverThePill()
    assertEquals(OverPill.OfATip(Tip.TabList), user.overPill)

    user.backdrop = BarBackdrop.Picture
    assertEquals(OverPill.Line, user.overPill)
    assertEquals("Next: Cat", user.line)
    assertEquals("Source", user.peekOn)
  }

  @Test
  fun withThePillHiddenPredictiveBackNamesAllOfWhatPeeksIn() {
    assertEquals("Source · Landscape", plain(at = "u1").peekBack(BarSeen.Nothing))

    val user = unseen()
    user.opens("sailboat")
    assertEquals("Kept · from Landscape · u3", user.peekBack(BarSeen.Nothing))
    user.keeps("s1")
    user.swipesOnTo("s1")
    assertEquals("Source · Sailboat", user.peekBack(BarSeen.Nothing))
  }

  @Test
  fun theBarSaysWhereACloseLandsOnABlocksLastItemAndWithFinds() {
    val user = plain(at = "u7")
    assertFalse(user.saysTheClose())

    user.chooses("u8")
    assertTrue(user.saysTheClose())
    assertFalse(user.saysTheClose(BarSeen.OnlyPill))

    user.keeps("bay")
    assertTrue(user.saysTheClose())
    user.swipesOnTo("bay")
    assertTrue(user.saysTheClose(BarSeen.OnlyPill))
  }

  @Test
  fun aPeekNamesNothingThePillOrTheLineHas() {
    val user = unseen()
    user.opens("sailboat")
    assertEquals("Kept post", user.peekBack)
    assertEquals("Kept post", user.peekOn)

    user.keeps("s1", "s2")
    assertEquals("Kept · from Sailboat · s1", user.peekOn)

    user.swipesOnTo("s1")
    assertEquals("Source · Sailboat", user.peekBack)
    assertEquals("Kept · from Sailboat · s2", user.peekOn)

    user.swipesOnTo("s2")
    assertEquals("Kept post", user.peekOn)
  }

  @Test
  fun aPostOpenedAloneIsNamedByItsTitle() {
    val user = unseen()
    user.opensAlone("bay")
    user.reads("1 | Next: Unseen · 3 of 48", "bay. Then back to Unseen, 3 of 48. Open the queue")
  }

  @Test
  fun aPostKeptWithoutOpeningItIsNamedByItsTitle() {
    val user = unseen()
    user.keeps("bay")
    assertEquals("Next: 1 found here", user.line)
    assertEquals("Kept · from Landscape · bay", user.peekOn)

    user.swipesOnTo("bay")
    user.reads("1 | Next: Unseen · 3 of 48", "bay. Then back to Unseen, 3 of 48. Open the queue")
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
  }

  @Test
  fun aFindGoneThroughIsNamedAfterASwipeBack() {
    val user = unseen()
    user.opens("sailboat")
    user.swipesOnTo("u3")
    user.swipesBackTo("sailboat")
    user.swipesBackTo("u3")
    assertEquals("Next: Sailboat", user.line)
    assertEquals("Source", user.peekOn)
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
    user.reads("1 | 1 of 1 | Next: item 3 of 4", "Sailboat, 1 of 1. Then on with item 3 of 4. Open the queue")
    assertEquals("Source", user.peekOn)
    user.swipesOnTo("harbour")
  }

  @Test
  fun aFindOfAClosedLastItemNamesTheEnd() {
    val user = plain(at = "u8")
    user.opens("sailboat")
    user.keeps("s1")
    user.closes("u8")
    user.reads(
      "1 | 1 kept | End of the queue",
      "Sailboat, 1 kept. Then the end of the queue. Open the queue",
    )
  }

  @Test
  fun aFindWithNoItemOfTheQueueLeftNamesTheEnd() {
    val user = Walker("landscape", "landscape" to emptyList())
    user.opens("sailboat")
    user.closes("landscape")
    user.reads("1 | Next: End of the queue", "Sailboat. Then the end of the queue. Open the queue")
    assertNull(user.line)
  }

  @Test
  fun aSwipeBackPastAClosedItemHasNoEdge() {
    val user = unseen()
    user.opens("sailboat")
    user.keeps("s1")
    user.closes("u3")
    assertEquals("Kept · from Landscape · u2", user.peekBack)

    user.swipesOnTo("s1")
    user.swipesOnTo("u4")
    assertEquals("Kept · from Sailboat · s1", user.peekBack)
  }

  @Test
  fun anotherFindOfTheSameItemIsNamed() {
    val user = unseen()
    user.keeps("bay", "gull")
    user.swipesOnTo("bay")
    assertEquals("Next: gull", user.line)
    assertEquals("Kept post", user.peekOn)

    user.swipesOnTo("gull")
    assertEquals("Kept · from Landscape · bay", user.peekBack)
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
    assertEquals("Kept post", user.peekOn)
  }

  @Test
  fun findsLeftBehindOnDifferentItemsFollowEachOther() {
    val user = unseen()
    user.keeps("bay")
    user.chooses("u5")
    user.keeps("gull")
    user.chooses("u48")
    assertEquals("Next: 2 found earlier", user.line)
    assertEquals("Kept · from Landscape · bay", user.peekOn)

    user.swipesOnTo("bay")
    assertEquals("Next: gull", user.line)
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
    assertEquals("Source", user.peekOn)

    user.swipesOnTo("stormglass")
    user.reads(
      "1 | Next: Unseen · 3 of 48",
      "Stormglass, opened for later. Then back to Unseen, 3 of 48. Open the queue",
    )

    user.keeps("g1", "g2")
    assertEquals(
      "Stormglass, opened for later, 2 kept. Then back to Unseen, 3 of 48. Open the queue",
      user.pill?.last(),
    )
    user.swipesOnTo("g1")
    user.reads("1 | 1 of 2 | Unseen · 3 of 48", "Stormglass, 1 of 2. Then back to Unseen, 3 of 48. Open the queue")
  }

  @Test
  fun aLaterSearchLeftBehindThatWaitedForASearchGoneIntoIsNamed() {
    val user = inSailboat()
    user.opensForLater("stormglass")
    user.swipesOnTo("s1")
    user.swipesOnTo("s2")
    user.chooses("u48")
    assertEquals("Next: Stormglass", user.line)
    assertEquals(", next Stormglass", user.spokenNext)
    assertEquals("Source", user.peekOn)
  }

  @Test
  fun aBookOpenedFromAnItemReadsAsThatItem() {
    val user = inSailboat()
    user.swipesOnTo("s1")
    user.swipesOnTo("s2")
    user.assertABookOpenedHereReadsAsTheItem()

    user.keeps("gull")
    user.assertABookOpenedHereReadsAsTheItem()

    user.chooses("u3")
    user.assertABookOpenedHereReadsAsTheItem()
  }

  @Test
  fun aLaterSearchThatWaitedForASourceOfTheRun() {
    val user = unseen(at = "u12")
    user.opensForLater("stormglass")
    assertEquals("Next: Stormglass", user.line)

    user.swipesOnTo("stormglass")
    user.reads(
      "1 | Next: Unseen · 13 of 48",
      "Stormglass, opened for later. Then on with Unseen, 13 of 48. Open the queue",
    )
    assertNull(user.line)

    user.keeps("g1", "g2")
    user.swipesOnTo("g1")
    user.reads(
      "1 | 1 of 2 | Unseen · 13 of 48",
      "Stormglass, 1 of 2. Then on with Unseen, 13 of 48. Open the queue",
    )
  }

  @Test
  fun aFindLeftBehindInARunComesBeforeItsEnd() {
    val user = inSailboat()
    user.chooses("u48")
    assertEquals("Next: 2 found earlier", user.line)

    user.swipesOnTo("s1")
    user.reads("1 | 1 of 2 | Unseen · end", "Sailboat, 1 of 2. Then the end of the unseen posts. Open the queue")
    user.swipesOnTo("s2")
    user.reads("1 | 2 of 2 | Next: Unseen · end", "Sailboat, 2 of 2. Then the end of the unseen posts. Open the queue")
    assertNull(user.line)
    assertTrue(user.isOnToFinds)
  }

  @Test
  fun aFindLeftBehindInTheQueueComesBeforeItsEnd() {
    val user = plain(at = "u3")
    user.opens("sailboat")
    user.keeps("s1", "s2")
    user.chooses("u8")
    user.swipesOnTo("s1")
    user.reads("1 | 1 of 2 | End of the queue", "Sailboat, 1 of 2. Then the end of the queue. Open the queue")
    user.swipesOnTo("s2")
    user.reads("1 | 2 of 2 | Next: End of the queue", "Sailboat, 2 of 2. Then the end of the queue. Open the queue")
    assertNull(user.line)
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
    user.reads("1 | 1 of 2 | Sort", "Sailboat, 1 of 2. Then Sort. Back to Sort")
    user.swipesOnTo("s2")
    user.reads("1 | 2 of 2 | Next: Sort", "Sailboat, 2 of 2. Then Sort. Back to Sort")
    assertNull(user.line)
  }

  @Test
  fun aBaseItemOnItsOwnIsNamedByItsPlaceInTheQueue() {
    val user = Walker("landscape", "landscape" to emptyList(), "harbour" to emptyList())
    user.opens("sailboat")
    user.reads("1 | Next: item 2 of 3", "Sailboat. Then back to item 2 of 3. Open the queue")
  }

  @Test
  fun aPostJustKeptFromASourceOfTheQueueReadsAsAnyItemOfItsBlock() {
    val user = plain(at = "landscape")
    user.keeps("new")
    user.swipesOnTo("new")
    assertNull(user.pill)
    assertEquals("Next: u1", user.line)
    assertEquals(", last, next u1", user.spokenNext)
    assertTrue(user.isOnToFinds)
    assertEquals("Kept post", user.peekOn)
    assertEquals("Source", user.peekBack)
  }

  @Test
  fun whereAFindWithNoArrowLeavesItsBlockTheLineNamesWhatComes() {
    val user = Walker("landscape", "landscape" to emptyList(), "cat" to emptyList())
    user.keeps("new")
    assertNull(user.line)

    user.swipesOnTo("new")
    assertNull(user.pill)
    assertEquals("Next: Cat", user.line)
    assertEquals(", last, next Cat", user.spokenNext)
    assertEquals("Source", user.peekOn)
  }

  @Test
  fun onASourceWithNothingKeptTheLineNamesTheSearchOpenedForLater() {
    val user = Walker("landscape", "landscape" to emptyList(), "cat" to emptyList())
    user.opensForLater("stormglass")
    assertEquals("Next: Stormglass", user.line)
    assertEquals(", next Stormglass", user.spokenNext)
    assertEquals("Source", user.peekOn)

    user.swipesOnTo("stormglass")
    user.finds.notNow()
    assertNull(user.pill)
    assertEquals("Next: Cat", user.line)
  }

  @Test
  fun betweenTwoItemsOfTheQueueThereAreNoWordsForFinds() {
    val user = plain(at = "u2")
    assertNull(user.pill)
    assertNull(user.line)
    assertNull(user.paneTitle)
    assertFalse(user.isOnToFinds)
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
