package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.api.Feed
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.data.StartOn
import dev.marzahn.sankaku.features.post.actedOn
import dev.marzahn.sankaku.features.post.openedFrom
import dev.marzahn.sankaku.queue.KeptPost
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.testing.TestClock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

private const val END = "end"

private const val BROWSE = "Browse"

private const val ADULT = "x"

private const val UNRATED = "?"

private fun post(name: String) = when {
  name.startsWith(ADULT) -> keptPost(name, rating = "e")
  name.startsWith(UNRATED) -> keptPost(name).copy(rating = null)
  else -> keptPost(name)
}

private fun known(rating: String) = KeptPost(lowercaseTags = emptyList(), rating, type = null)

private fun queueOf(at: String, clock: TestClock, blocks: List<Pair<String, List<String>>>): SavedTabs {
  val items = blocks.flatMap { (source, posts) ->
    listOf(SavedTab(source, listOf(Route.Grid(listOf(source))))) +
      posts.map { SavedTab(it, listOf(post(it)), block = source, keptAt = clock.now().epochSeconds) }
  }
  return SavedTabs(items.indexOfFirst { it.id == at }, items)
}

internal class PhoneUser(
  saved: SavedTabs,
  private val clock: TestClock = TestClock(),
  background: TabsBackground? = null,
) {
  constructor(
    at: String,
    vararg blocks: Pair<String, List<String>>,
    clock: TestClock = TestClock(),
    background: TabsBackground? = null,
  ) : this(queueOf(at, clock, blocks.toList()), clock, background)

  val gOnly = MutableStateFlow(false)
  val knownPosts = MutableStateFlow(emptyMap<String, KeptPost>())
  val seen = SeenStore(InMemoryTextFile(), clock)
  val tabs: TabsController = TabsController(
    RecordingTabStateStore(saved),
    background,
    clock = clock,
    history = QueueHistory(seen),
    moveRules = MoveRules.Path,
    gOnlyFilter = GOnlyFilter(gOnly, knownPosts),
  )
  private val navigator = TabsNavigator(tabs)
  private val undo = ClosedTabUndo(tabs)
  val deck = SortDeck(tabs, undo)
  val upNext = noUpNext(tabs, deck = deck)

  fun relaunched(): PhoneUser {
    val file = InMemoryTextFile()
    FileTabStateStore(file, clock = clock).save(tabs.saved())
    clock.advanceBy(1.seconds)
    return PhoneUser(checkNotNull(FileTabStateStore(file, clock = clock).load()), clock)
  }

  val runFigures: String?
    get() = tabs.keptRunKind()?.let { runPillText(it, checkNotNull(tabs.runProgress())).figures }

  val shown: String get() = nameOf(tabs.activeTab)

  fun nameOf(tab: TabState): String = when (val top = tab.top) {
    is Route.Post -> top.id
    is Route.Grid -> top.tags.singleOrNull() ?: BROWSE
    else -> error("Not in these queues: $top")
  }

  fun item(name: String): TabState = tabs.tabs.value.single { nameOf(it) == name }

  fun names(): Set<String> = tabs.tabs.value.mapTo(mutableSetOf(), ::nameOf)

  fun ids(names: List<String>) = names.map { item(it).id }

  fun opens(tag: String) = navigator.goTo(Route.Grid(listOf(tag)))

  fun opensAlone(post: String) = navigator.goTo(keptPost(post))

  fun opensForLater(tag: String) {
    clock.advanceBy(1.seconds)
    navigator.openInNewTab(Route.Grid(listOf(tag)))
  }

  fun keeps(vararg posts: String) = posts.forEach {
    clock.advanceBy(1.seconds)
    navigator.openInNewTab(post(it))
  }

  fun chooses(name: String) {
    tabs.endKeptRun()
    tabs.showAtStart(item(name).id)
  }

  fun startsRun(kind: KeptRunKind, posts: List<String>, at: String) {
    when (kind) {
      KeptRunKind.Kept -> tabs.startKeptRun(ids(posts), item(at).id)
      KeptRunKind.Unseen -> tabs.startUnseenRun(ids(posts), item(at).id)
      KeptRunKind.Later -> tabs.startLaterRun(ids(posts), item(at).id)
    }
  }

  fun peeksAhead(): String = tabs.neighbour(forward = true)?.let(::nameOf) ?: END

  fun swipesOn(): String = if (upNext.forward()) shown else END

  fun swipesBack(): String? = if (tabs.previous()) shown else null

  fun goesBack(): String? = if (tabs.backStep() == null) null else navigator.goBack().let { shown }

  fun closes(name: String) = checkNotNull(tabs.close(item(name).id))

  fun dragsDown(name: String) = undo.dragClose(item(name).id, upNext)

  fun undoesLastClose() = undo.undo()

  fun undoes(closed: ClosedTab) = undo.undo(closed, Closing.Closed)

  fun clearsViewed() = tabs.clearViewed(seen)

  private fun dto(post: String) = PostDto(id = post, md5 = "m$post", rating = "g", status = "active")

  fun marksUnseen(post: String) {
    clock.advanceBy(1.seconds)
    tabs.keepAgain(item(post).id)
  }

  fun likes(post: String) {
    clock.advanceBy(1.seconds)
    actedOn(seen, tabs)(dto(post))
  }

  fun opensFrom(post: String, tag: String) {
    clock.advanceBy(1.seconds)
    openedFrom(tabs, actedOn(seen, tabs))(dto(post))
    opens(tag)
  }

  fun swipesOnThrough(vararg names: String) {
    for (name in names) {
      assertEquals(listOf(name, name), listOf(peeksAhead(), swipesOn()))
    }
  }

  fun swipesBackThrough(vararg names: String) {
    for (name in names) {
      val peeking = tabs.neighbour(forward = false)?.let(::nameOf)
      assertEquals(listOf<String?>(name, name), listOf(peeking, swipesBack()))
    }
  }
}

class PhoneQueueTest {
  private val posts = (1..8).map { "U$it" }

  private fun user(at: String = "U3") = PhoneUser(at, "S" to posts.take(5), "T" to posts.drop(5))

  private fun PhoneUser.findsTwoDeep() {
    opens("A")
    keeps("a1", "a2")
    swipesOnThrough("a1", "a2")
    opens("B")
    keeps("b1")
    swipesOnThrough("b1", "a2", "U3")
  }

  @Test
  fun whatIsFoundTwoDeepInARunComesUpAndTheRunGoesOnWithItsPlaceAndTotal() {
    for (kind in KeptRunKind.entries) {
      val user = user()
      user.startsRun(kind, posts, at = "U3")
      user.findsTwoDeep()
      assertEquals("3 of 8", runPillText(kind, checkNotNull(user.tabs.runProgress())).figures)
      user.swipesOnThrough("U4")
      assertEquals("4 of 8", runPillText(kind, checkNotNull(user.tabs.runProgress())).figures)
    }
  }

  @Test
  fun whatIsFoundTwoDeepInThePlainQueueComesUpAndTheQueueGoesOn() {
    val user = user()
    user.findsTwoDeep()
    user.swipesOnThrough("U4", "U5", "T")
  }

  @Test
  fun swipingBackShowsTheItemsShownBeforeAndSwipingOnShowsThemAgain() {
    val user = user()
    user.startsRun(KeptRunKind.Unseen, posts, at = "U3")
    user.findsTwoDeep()
    user.swipesOnThrough("U4")
    user.swipesBackThrough("U3", "a2", "b1", "B", "a2", "a1", "A", "U3", "U2")
    user.swipesOnThrough("U3", "A", "a1", "a2", "B", "b1", "a2", "U3", "U4", "U5")
  }

  @Test
  fun aSwipeBackOutOfASearchShowsThePostItWasOpenedFrom() {
    val user = user()
    user.opens("A")
    user.swipesBackThrough("U3", "U2")
  }

  @Test
  fun aRecommendedPostKeptFromARunsPostComesOnTheNextSwipe() {
    val user = user()
    user.startsRun(KeptRunKind.Unseen, posts, at = "U3")
    user.keeps("recommended")
    user.swipesOnThrough("recommended", "U3", "U4")
  }

  @Test
  fun postsKeptFromASearchLeftWithBackComeOnTheNextSwipes() {
    val user = user()
    user.opens("A")
    user.keeps("a1", "a2")
    assertEquals("U3", user.goesBack())
    user.swipesOnThrough("a1", "a2", "U3", "U4")
  }

  @Test
  fun aPostKeptInASearchOpenedFromAFindStaysToComeAfterBack() {
    val user = user()
    user.opens("A")
    user.keeps("a1", "a2")
    user.swipesOnThrough("a1", "a2")
    user.opens("B")
    user.keeps("b1")
    assertEquals("a2", user.goesBack())
    user.swipesOnThrough("b1", "a2", "U3", "U4")
  }

  @Test
  fun aSearchOpenedForLaterInARunComesAfterThePostsOfItsSource() {
    val user = user()
    user.startsRun(KeptRunKind.Unseen, posts, at = "U3")
    user.opensForLater("C")
    user.swipesOnThrough("U4", "U5", "C", "U6")
  }

  @Test
  fun findsLeftForAnotherPostOfTheRunComeBeforeItsEndCard() {
    val user = user()
    user.startsRun(KeptRunKind.Unseen, posts, at = "U3")
    user.opens("A")
    user.keeps("a1", "a2")
    user.goesBack()
    user.startsRun(KeptRunKind.Unseen, posts, at = "U7")
    user.swipesOnThrough("U8", "a1", "a2", END)
    assertEquals(UpNextCard.KeptEnd, user.upNext.card)
    assertEquals(KeptRunKind.Unseen, user.upNext.keptTally()?.kind)
  }

  @Test
  fun backFromAFindToItsSearchAndBackAgainShowsThePostItWasOpenedFrom() {
    val user = user()
    user.opens("A")
    user.keeps("a1")
    user.swipesOnThrough("a1")
    assertEquals(listOf<String?>("A", "U3"), List(2) { user.goesBack() })
  }

  @Test
  fun backRepeatedlyEndsByLeavingTheApp() {
    val user = user()
    user.findsTwoDeep()
    user.swipesOnThrough("U4")
    user.swipesBackThrough("U3", "a2")
    val steps = generateSequence { user.goesBack() }.take(50).toList()
    assertEquals("S", steps.last())
    assertNull(user.goesBack())
  }

  @Test
  fun aPostKeptInTheSourceGoneBackToComesNextAndThenThePostTheUserCameFrom() {
    val user = user()
    user.tabs.jumpTo(user.item("S").id)
    user.keeps("new")
    user.swipesOnThrough("new", "U3", "U4")
  }

  @Test
  fun aPostKeptInTheSourceGoneBackToFromARunComesNextAndThenTheRunGoesOn() {
    val user = user()
    user.startsRun(KeptRunKind.Unseen, posts, at = "U3")
    user.tabs.jumpTo(user.item("S").id)
    user.keeps("new")
    user.swipesOnThrough("new", "U3", "U4")
  }

  @Test
  fun aKeptPostLeftThroughItsTagStaysUnseenUntilItIsSwipedPast() {
    val user = user()
    user.opensFrom("U3", tag = "A")
    assertFalse(user.tabs.isDecided(user.item("U3")))
    user.clearsViewed()
    assertFalse(user.item("U3").viewedSinceKept(user.seen))

    user.swipesOnThrough("U3", "U4")
    assertTrue(user.tabs.isDecided(user.item("U3")))
    assertTrue(user.item("U3").later)
  }

  @Test
  fun closingAKeptPostLeftThroughItsTagDecidesIt() {
    val user = user()
    user.startsRun(KeptRunKind.Unseen, posts, at = "U3")
    user.opensFrom("U3", tag = "A")
    user.goesBack()
    assertEquals(KeptProgress(decided = 0, total = 8), user.tabs.runProgress()?.decisions)
    user.closes("U3")
    assertEquals(KeptProgress(decided = 1, total = 8), user.tabs.runProgress()?.decisions)
  }

  @Test
  fun aKeptPostMarkedUnseenAgainIsUndecidedUntilItIsSwipedPastAgain() {
    val user = user()
    user.swipesOnThrough("U4")
    user.marksUnseen("U3")
    user.startsRun(KeptRunKind.Unseen, posts, at = "U3")
    user.opensFrom("U3", tag = "A")
    assertFalse(user.item("U3").viewedSinceKept(user.seen))

    user.swipesOnThrough("U3", "U4")
    assertTrue(user.item("U3").viewedSinceKept(user.seen))
  }

  @Test
  fun aKeptPostLikedBeforeItsTagIsOpenedIsSeen() {
    val user = user()
    user.likes("U3")
    user.opensFrom("U3", tag = "A")
    assertTrue(user.item("U3").viewedSinceKept(user.seen))
  }

  @Test
  fun clearViewedTakesSeenAndLaterPostsAndLandsWhereASwipeForwardWould() {
    val user = user()
    user.swipesOnThrough("U4")
    user.opens("A")
    user.keeps("a1")
    user.goesBack()
    user.likes("U4")
    user.clearsViewed()
    assertEquals("a1", user.shown)
    assertEquals(setOf("S", "U1", "U2", "A", "a1", "U5", "T", "U6", "U7", "U8"), user.names())
  }

  @Test
  fun closingAPostLandsOnItsFindsAndUndoBringsItBack() {
    val user = user()
    user.keeps("recommended")
    val closed = user.closes("U3")
    assertEquals("recommended", user.shown)
    user.undoes(closed)
    assertEquals("U3", user.shown)
    user.swipesOnThrough("recommended", "U3", "U4")
  }

  @Test
  fun closingTheRunsLastPostLeftShowsItsEndCard() {
    val user = user()
    user.startsRun(KeptRunKind.Unseen, listOf("U3"), at = "U3")
    val closed = user.closes("U3")
    assertTrue(user.tabs.keptRunOver())
    user.undoes(closed)
    assertEquals("U3", user.shown)
    assertEquals(KeptRunKind.Unseen, user.tabs.keptRunKind())
  }

  @Test
  fun closingTheRunsLastPostsAfterAFindShowsTheEndCardOverTheFind() {
    val user = user()
    user.startsRun(KeptRunKind.Unseen, listOf("U3", "U4", "U5"), at = "U3")
    user.opens("A")
    user.keeps("a1")
    user.swipesOnThrough("a1", "U3")
    user.closes("U3")
    user.closes("U4")
    user.dragsDown("U5")
    assertEquals("a1", user.shown)
    assertEquals(UpNextCard.KeptEnd, user.upNext.card)
    assertEquals(3, user.upNext.keptTally()?.dropped?.size)

    user.undoesLastClose()
    assertEquals("U5", user.shown)
    assertEquals(KeptRunKind.Unseen, user.tabs.keptRunKind())
  }

  @Test
  fun closingTheRunsLastPostShowsItsFindsBeforeTheEndCard() {
    val user = user()
    user.startsRun(KeptRunKind.Unseen, listOf("U3"), at = "U3")
    user.keeps("recommended")
    user.dragsDown("U3")
    assertEquals("recommended", user.shown)
    assertNull(user.upNext.card)
    user.swipesOnThrough(END)
    assertEquals(UpNextCard.KeptEnd, user.upNext.card)
    assertEquals(1, user.upNext.keptTally()?.dropped?.size)
  }

  @Test
  fun closingAnotherItemWhileARunsLastFindIsShownKeepsItsEndCard() {
    for (other in listOf("U5", "waiting")) {
      val user = user()
      user.startsRun(KeptRunKind.Unseen, listOf("U3"), at = "U3")
      user.keeps("recommended", "waiting")
      user.dragsDown("U3")
      assertEquals("recommended", user.shown)
      if (other != "waiting") user.swipesOnThrough("waiting")
      user.closes(other)
      user.swipesOnThrough(END)
      assertEquals(UpNextCard.KeptEnd, user.upNext.card)
      assertEquals(1, user.upNext.keptTally()?.dropped?.size)
    }
  }

  @Test
  fun closingTheRunsLastPostWhileItsFindIsShownKeepsItsEndCard() {
    val user = user()
    user.startsRun(KeptRunKind.Unseen, listOf("U3"), at = "U3")
    user.keeps("recommended")
    user.swipesOnThrough("recommended")
    user.closes("U3")
    user.swipesOnThrough(END)
    assertEquals(UpNextCard.KeptEnd, user.upNext.card)
    assertEquals(1, user.upNext.keptTally()?.dropped?.size)
  }

  private fun PhoneUser.onAFindTwoDeep(kind: KeptRunKind) = apply {
    startsRun(kind, posts, at = "U2")
    closes("U2")
    opens("A")
    keeps("a1", "a2")
    swipesOnThrough("a1", "a2")
    opens("B")
    keeps("b1")
    swipesOnThrough("b1")
  }

  @Test
  fun aRelaunchOnAFindTwoDeepInARunGoesOnWithItsPlaceTotalAndTally() {
    for (kind in KeptRunKind.entries) {
      val stayed = user().onAFindTwoDeep(kind)
      val relaunched = user().onAFindTwoDeep(kind).relaunched()
      assertEquals("b1", relaunched.shown)
      assertEquals(stayed.runFigures, relaunched.runFigures)

      for (user in listOf(stayed, relaunched)) {
        user.swipesBackThrough("B", "a2", "a1", "A", "U3", "U1")
        user.swipesOnThrough("U3", "A", "a1", "a2", "B", "b1", "a2", "U3", "U4")
      }
      assertEquals("4 of 8", relaunched.runFigures)
      for (user in listOf(stayed, relaunched)) user.swipesOnThrough("U5", "U6", "U7", "U8", END)
      assertEquals(UpNextCard.KeptEnd, relaunched.upNext.card)
      assertEquals(stayed.upNext.keptTally(), relaunched.upNext.keptTally())
    }
  }

  @Test
  fun aStartOnTheQueueKeepsTheRunAndAStartOnBrowseEndsItAndKeepsTheFinds() {
    for (startOn in StartOn.entries) {
      val user = user()
      user.startsRun(KeptRunKind.Unseen, posts, at = "U3")
      user.keeps("recommended")
      val relaunched = user.relaunched()
      val privacy = PrivacySettings(InMemoryTextFile()).apply { setStartOn(startOn) }
      queueStart(relaunched.tabs, privacy, upNext = relaunched.upNext).launched()

      if (startOn == StartOn.Queue) {
        assertEquals("3 of 8", relaunched.runFigures)
      } else {
        assertEquals(BROWSE, relaunched.shown)
        assertNull(relaunched.runFigures)
        relaunched.chooses("U3")
      }
      relaunched.swipesOnThrough("recommended", "U3", "U4")
    }
  }

  @Test
  fun aSwipePassesOverWhatGOnlyHidesAndAHiddenFindComesUpOnceItIsOff() {
    val posts = listOf("U1", "xU2", "U3", "xU4", "U5")
    for (kind in KeptRunKind.entries + null) {
      val user = PhoneUser(at = "U3", "S" to posts)
      if (kind != null) user.startsRun(kind, posts, at = "U3")
      user.keeps("x1", "r1")
      user.gOnly.value = true
      user.swipesBackThrough("U1")
      user.swipesOnThrough("U3", "r1", "U3", "U5")

      user.gOnly.value = false
      val rest = generateSequence { user.swipesOn().takeIf { it != END } }.take(20).toList()
      assertTrue("x1" in rest, "$kind shows $rest")
    }
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun thePeekFollowsGOnlyAndTheRatingAPostIsKnownBy() = runTest(UnconfinedTestDispatcher()) {
    val user = PhoneUser(at = "U1", "S" to listOf("U1", "?U2", "U3"), background = inTheBackgroundOnTheTestThread())
    val peek by derivedStateOf(user::peeksAhead)
    assertEquals("?U2", peek)
    user.gOnly.value = true
    assertEquals("U3", peek)
    user.knownPosts.value = mapOf("?U2" to known(rating = "s"))
    assertEquals("?U2", peek)
    user.knownPosts.value = mapOf("?U2" to known(rating = "e"))
    assertEquals("U3", peek)
    user.gOnly.value = false
    assertEquals("?U2", peek)
  }

  @Test
  fun closingAnItemWithGOnlyOnLandsOnOneItShows() {
    val user = PhoneUser(at = "U3", "S" to listOf("U1", "xU2", "U3", "xU4", "U5"))
    user.gOnly.value = true
    user.closes("U3")
    assertEquals("U5", user.shown)
    user.closes("U5")
    assertEquals("U1", user.shown)
  }

  @Test
  fun aQueueSavedWithItsStepsAndNoPathGoesBackAlongThem() {
    val saved = PhoneUser(at = "U6", "S" to posts.take(5), "T" to posts.drop(5)).tabs.saved()
    val steps = listOf(SavedJump(to = "U3", from = "U1", moved = true), SavedJump(to = "U6", from = "U3"))
    val relaunched = PhoneUser(saved.copy(path = null, jumps = steps))
    assertEquals(listOf<String?>("U3", "U1"), List(2) { relaunched.goesBack() })
  }

  private fun queueWithSteps() = user(at = "U6").tabs.saved().copy(
    path = null,
    jumps = listOf(
      SavedJump(to = "U3", from = "U1", moved = true, step = "1"),
      SavedJump(to = "U8", from = "U7", step = "2"),
      SavedJump(to = "U6", from = "U3", step = "3"),
    ),
  )

  @Test
  fun theStepsAnOlderVersionSavedStayInWhatIsSaved() {
    val saved = queueWithSteps()
    val user = PhoneUser(saved)
    user.goesBack()
    user.swipesOnThrough("U4")
    user.undoes(user.closes("U7"))
    val reopened = user.item("U7").id.value
    val steps = saved.jumps.map { if (it.from == "U7") it.copy(from = reopened) else it }
    assertEquals(steps, user.relaunched().tabs.saved().jumps)
  }

  @Test
  fun clearingTheQueueLeavesNothingOfThePathInWhatIsSaved() {
    val user = PhoneUser(queueWithSteps()).onAFindTwoDeep(KeptRunKind.Unseen)
    user.tabs.clearAll()
    user.tabs.forgetClosed()
    val saved = user.tabs.saved()
    assertEquals(SavedPath(QueuePath(PathBase.Queue, user.tabs.active.value)), saved.path)
    assertEquals(emptyList(), saved.jumps)
    assertEquals(listOf(BROWSE), user.relaunched().names().toList())
  }

  @Test
  fun signingOutLeavesTheRunAndItsPathAsTheyWere() {
    val user = user()
    user.tabs.pinFeeds(listOf(Feed.Following))
    user.onAFindTwoDeep(KeptRunKind.Unseen)
    val before = user.tabs.saved()

    user.tabs.pinFeeds(emptyList())
    assertEquals(before.path, user.tabs.saved().path)
    assertEquals(before.tabs.filter { it.kind != QueueKind.Feed }.map { it.id }, user.tabs.saved().tabs.map { it.id })
  }

  @Test
  fun aPostOpenedAloneClosesWithBackAndThePathIsAsBefore() {
    val user = user()
    user.opensAlone("recommended")
    assertEquals("U3", user.goesBack())
    user.swipesOnThrough("U4")
    user.swipesBackThrough("U3", "U2")
  }

  @Test
  fun choosingARowOfTheQueuePageGoesOnFromThere() {
    val user = user()
    user.opens("A")
    user.keeps("a1")
    user.goesBack()
    user.chooses("T")
    user.swipesOnThrough("U6", "U7", "U8")
  }

  @Test
  fun goneIntoASourceFromSortItsPostsAndFindsComeUpAndThenTheDeck() {
    val user = PhoneUser(at = "Other", "Other" to emptyList(), "New" to emptyList(), "Next" to emptyList())
    user.deck.start()
    while (user.deck.card?.let { it !== user.item("New") } == true) user.deck.later()
    user.deck.goIn()
    user.keeps("n1")
    user.swipesOnThrough("n1")
    user.opens("A")
    user.keeps("a1")
    user.swipesOnThrough("a1", "n1")
    assertEquals(Ahead.Sort, user.upNext.ahead())
    assertEquals(END, user.swipesOn())
    assertTrue(user.deck.shown)
  }

  @Test
  fun backWhileTheDeckWaitsGoesToTheItemTheUserCameFrom() {
    val user = PhoneUser(at = "Other", "Other" to emptyList(), "New" to emptyList(), "Next" to emptyList())
    user.deck.start()
    while (user.deck.card?.let { it !== user.item("New") } == true) user.deck.later()
    user.deck.goIn()
    user.keeps("n1")
    user.opensForLater("C")
    user.swipesOnThrough("n1", "C")
    assertEquals(listOf<String?>("n1", "New"), List(2) { user.goesBack() })
  }

  @Test
  fun movingOnFromASourceWithNoKeptPostOffersTheSearchesOpenedForLaterOnIt() {
    val user = PhoneUser(at = "sky", "sky" to emptyList(), "T" to listOf("U1"))
    val finds = BlockFinds(user.tabs, user.deck)
    user.opensForLater("cloud")
    user.opensForLater("sun")

    user.swipesOnThrough("cloud")

    assertEquals("Sky", finds.offer?.name)
    assertEquals(listOf("cloud", "sun"), finds.finds.map(user::nameOf))
    assertEquals(user.item("cloud"), finds.next)
  }

  @Test
  fun aSourceTheSwipesReturnToOffersItsFindsOnlyOnceItIsLeftForGood() {
    val user = PhoneUser(at = "sky", "sky" to emptyList(), "T" to listOf("U1"))
    val finds = BlockFinds(user.tabs, user.deck)
    user.item("sky").markTouched(Route.Grid(listOf("sky")))
    user.opensForLater("cloud")
    user.opens("A")
    user.swipesBackThrough("sky")

    user.swipesOnThrough("A", "sky")
    assertNull(finds.offer)

    user.swipesOnThrough("cloud")
    assertEquals(listOf("cloud"), finds.finds.map(user::nameOf))
  }

  @Test
  fun aKeptPostWithoutASourceStaysUndecidedWhenLeftForASearchOpenedForLaterOnIt() {
    val user = PhoneUser(SavedTabs(0, listOf(SavedTab("U1", listOf(post("U1"))))))
    user.opensForLater("cloud")

    user.swipesOnThrough("cloud")

    assertFalse(user.tabs.isDecided(user.item("U1")))
  }
}
