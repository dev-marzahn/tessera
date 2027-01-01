package dev.marzahn.sankaku.tabs

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.ui.Message
import dev.marzahn.sankaku.ui.Messages
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Tag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class ClearViewedTest {
  private var now = Instant.parse("2026-11-01T12:00:00Z")
  private val clock = object : Clock {
    override fun now() = now
  }
  private val seen = SeenStore(InMemoryTextFile(), clock)
  private val tabs = TabsController(clock = clock)
  private val messages = Messages()
  private val clearViewed = ClearViewed(tabs, seen, ClearedUndoOnTopLine(ClosedTabUndo(tabs), messages))

  private fun grid(tag: String) = Route.Grid(listOf(tag))

  private fun post(id: String) = Route.Post(id, "md5$id", listOf("a"), label = "Post $id")

  private fun titles() = tabs.tabs.value.map { it.title }

  private fun queue() {
    tabs.open(grid("a"), background = false)
    listOf("p1", "p2", "p3").forEach { tabs.openInBlock(listOf(grid("a"), post(it))) }
    tabs.open(grid("b"), background = true)
    tabs.open(Route.Grid(listOf("feed:following")), background = true)
  }

  private fun see(id: String) {
    now += 1.minutes
    seen.record(id, "md5$id")
  }

  @Test
  fun itClearsExactlyTheKeptPostsSeenSinceTheyWereKept() {
    queue()
    now += 1.minutes
    see("p1")
    see("p3")

    val closed = tabs.clearViewed(seen)!!

    assertEquals(2, closed.size)
    assertEquals(listOf("Browse", "A", "Post p2", "B", "Following"), titles())
  }

  @Test
  fun backAfterClearingAPostJumpedToGoesWhereTheJumpCameFrom() {
    queue()
    tabs.open(grid("c"), background = false)
    listOf("q1", "q2").forEach { tabs.openInBlock(listOf(post(it))) }
    val b = tabs.tabs.value.single { it.top == grid("b") }
    tabs.activate(b.id)
    tabs.jumpTo(tabs.tabs.value.single { it.top == post("q1") }.id)
    now += 1.minutes
    see("q1")

    tabs.clearViewed(seen)
    assertEquals(post("q2"), tabs.activeTab.top)
    TabsNavigator(tabs).goBack()

    assertSame(b, tabs.activeTab)
  }

  @Test
  fun aPostSeenBeforeItWasKeptIsNotCleared() {
    queue()
    see("p1")
    now += 1.minutes
    tabs.keepAgain(tabs.tabs.value.single { it.top == post("p1") }.id)

    assertNull(tabs.clearViewed(seen))
    assertEquals(0, tabs.viewedKeptPosts(seen).size)
  }

  @Test
  fun theCurrentItemSeenIsClearedTooAndTheNextItemLeftComesForward() {
    queue()
    see("p1")
    see("p2")
    tabs.activate(tabs.tabs.value.single { it.top == post("p1") }.id)

    assertEquals(2, clearViewed.status()?.count)
    val closed = tabs.clearViewed(seen)!!

    assertEquals(2, closed.size)
    assertEquals(listOf("Browse", "A", "Post p3", "B", "Following"), titles())
    assertEquals("Post p3", tabs.activeTab.title)
  }

  @Test
  fun goingThroughKeptTheClearedCurrentPostGivesWayToTheRunsNextPost() {
    queue()
    val (p1, p3) = listOf("p1", "p3").map { id -> tabs.tabs.value.single { it.top == post(id) }.id }
    tabs.startKeptRun(listOf(p1, p3), at = p1)
    see("p1")

    tabs.clearViewed(seen)!!

    assertEquals(p3, tabs.active.value)
    assertEquals(1 to 1, tabs.keptPlace())
  }

  @Test
  fun goingThroughKeptTheClearedLastPostOfTheRunEndsItAndMovesOnInTheQueue() {
    queue()
    val p1 = tabs.tabs.value.single { it.top == post("p1") }.id
    tabs.startKeptRun(listOf(p1), at = p1)
    see("p1")

    tabs.clearViewed(seen)!!

    assertEquals("Post p2", tabs.activeTab.title)
    assertNull(tabs.keptPlace())
    assertNull(tabs.keptRunKind())
  }

  @Test
  fun theCurrentItemLastInTheQueueGivesWayToTheItemBefore() {
    tabs.open(grid("a"), background = false)
    listOf("p1", "p2").forEach { tabs.openInBlock(listOf(grid("a"), post(it))) }
    see("p1")
    see("p2")
    tabs.activate(tabs.tabs.value.single { it.top == post("p2") }.id)

    tabs.clearViewed(seen)!!

    assertEquals(listOf("Browse", "A"), titles())
    assertEquals("A", tabs.activeTab.title)
  }

  @Test
  fun clearingEveryItemLeavesAFreshBrowseGrid() {
    tabs.open(grid("a"), background = false)
    tabs.openInBlock(listOf(grid("a"), post("p1")))
    tabs.tabs.value.filter { !it.kind.isKept }.forEach { tabs.close(it.id) }
    see("p1")
    tabs.activate(tabs.tabs.value.single { it.top == post("p1") }.id)

    tabs.clearViewed(seen)!!

    assertEquals(listOf("Browse"), titles())
    assertEquals("Browse", tabs.activeTab.title)
  }

  @Test
  fun undoBringsTheClearedCurrentItemBackAsTheCurrentItem() {
    queue()
    see("p1")
    see("p2")
    val p1 = tabs.tabs.value.single { it.top == post("p1") }.id
    tabs.activate(p1)
    val before = titles()

    val closed = tabs.clearViewed(seen)!!
    tabs.reopen(closed)

    assertEquals(before, titles())
    assertEquals(post("p1"), tabs.activeTab.top)
  }

  @Test
  fun itIsOneEntryInRecentlyClosedAndUndoRestoresThemAtTheirPlaces() {
    queue()
    see("p1")
    see("p3")
    val before = tabs.tabs.value.map { it.id to it.title }
    val active = tabs.active.value

    val closed = tabs.clearViewed(seen)!!

    assertEquals(listOf(closed), tabs.closed.value)
    assertTrue(closed.cleared)
    assertEquals("2 posts", closed.title)
    tabs.reopen(closed)

    assertEquals(before.map { it.second }, titles())
    assertEquals(active, tabs.active.value)
    assertTrue(tabs.closed.value.isEmpty())
    val head = tabs.tabs.value.single { it.title == "A" }
    assertEquals(
      listOf("Post p1", "Post p2", "Post p3"),
      tabs.tabs.value.filter { it.block == head.id }.map { it.title },
    )
    assertEquals(2, tabs.viewedKeptPosts(seen).size)
  }

  @Test
  fun aSinglePostIsAlsoOneClearedEntryAndUndoDoesNotActivateIt() {
    queue()
    see("p2")
    val active = tabs.active.value

    val closed = tabs.clearViewed(seen)!!

    assertEquals("1 post", closed.title)
    tabs.reopen(closed)
    assertEquals(active, tabs.active.value)
  }

  @Test
  fun clearingEndsTheSessionSoLaterGoesAfterOnlyWhatWasAddedSince() {
    queue()
    see("p1")
    val first = tabs.sessions.current

    tabs.clearViewed(seen)

    assertNotEquals(first, tabs.sessions.current)
    tabs.open(grid("fresh"), background = true)
    tabs.open(grid("fresher"), background = true)
    assertEquals(listOf("Fresh", "Fresher"), titles().takeLast(2))
  }

  @Test
  fun nothingToClearChangesNothingAndKeepsTheSession() {
    queue()
    val session = tabs.sessions.current
    val before = titles()

    assertNull(tabs.clearViewed(seen))
    assertEquals(0, clearViewed())

    assertEquals(session, tabs.sessions.current)
    assertEquals(before, titles())
    assertTrue(tabs.closed.value.isEmpty())
  }

  @Test
  fun relaunchingDoesNotStartANewSessionButClearViewedDoes() {
    queue()
    see("p1")
    val session = tabs.sessions.current

    val relaunched = TabsController(RecordingTabStateStore(tabs.saved()), clock = clock)
    assertEquals(session, relaunched.sessions.current)
    relaunched.open(grid("fresh"), background = true)
    assertEquals(session, relaunched.tabs.value.single { it.title == "Fresh" }.addedIn)

    tabs.clearViewed(seen)
    val afterClear = TabsController(RecordingTabStateStore(tabs.saved()), clock = clock)
    assertNotEquals(session, tabs.sessions.current)
    assertEquals(tabs.sessions.current, afterClear.sessions.current)
  }

  @Test
  fun aFileWithoutASessionStartsOne() {
    val controller = TabsController(
      RecordingTabStateStore(SavedTabs(0, listOf(SavedTab("old", listOf(grid("old")))))),
      clock = clock,
    )

    assertEquals(controller.sessions.current.value, controller.saved().session)
    assertNotEquals("", controller.sessions.current.value)
  }

  @Test
  fun everyKeptPostSeenSuggestsClearingAndAnUnseenOneDoesNot() {
    queue()
    assertEquals(ClearViewedStatus(count = 0, suggested = false), clearViewed.status())
    see("p1")
    see("p2")
    assertEquals(ClearViewedStatus(count = 2, suggested = false), clearViewed.status())

    see("p3")

    assertEquals(ClearViewedStatus(count = 3, suggested = true), clearViewed.status())
  }

  @Test
  fun noKeptPostsSuggestsNothing() {
    assertEquals(ClearViewedStatus(count = 0, suggested = false), clearViewed.status())
  }

  @Test
  fun theCountIncludesTheCurrentItemWhenItIsSeen() {
    queue()
    see("p1")
    see("p2")
    see("p3")
    tabs.activate(tabs.tabs.value.single { it.top == post("p3") }.id)

    assertEquals(ClearViewedStatus(count = 3, suggested = true), clearViewed.status())
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun theTopLineSaysClearedWithAShortUndoThatRestores() = runTest(UnconfinedTestDispatcher()) {
    queue()
    see("p1")
    see("p2")
    val shown = mutableListOf<Message>()
    backgroundScope.launch { messages.messages.collect { shown += it } }

    assertEquals(2, clearViewed())

    val message = shown.single()
    assertEquals("Cleared 2", message.text)
    assertEquals("Undo", message.actionLabel)
    assertTrue(message.short)
    assertFalse(tabs.tabs.value.any { it.top == post("p1") })

    message.onAction()

    assertTrue(tabs.tabs.value.any { it.top == post("p1") })
    assertTrue(tabs.tabs.value.any { it.top == post("p2") })
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun onThePillTheUndoIsItsArrowAndNothingShowsOnTheTopLine() = runTest(UnconfinedTestDispatcher()) {
    queue()
    see("p1")
    see("p2")
    val shown = mutableListOf<Message>()
    backgroundScope.launch { messages.messages.collect { shown += it } }
    val pill = ClosedTabUndo(tabs)

    assertEquals(2, ClearViewed(tabs, seen, ClearedUndo { pill.opened(it, Closing.Cleared) })())

    assertTrue(shown.isEmpty())
    assertEquals(tabs.closed.value.last(), pill.pending.value?.closed)
    assertFalse(tabs.tabs.value.any { it.top == post("p1") })

    pill.undo()

    assertTrue(tabs.tabs.value.any { it.top == post("p1") })
    assertTrue(tabs.tabs.value.any { it.top == post("p2") })
    assertNull(pill.pending.value)
  }

  @OptIn(ExperimentalTestApi::class)
  @Tag("heavy")
  @Tag("queue")
  @Test
  fun thePillsUndoOutlivesTheClearsOwnMoveAndEndsAtTheNextAction() = runComposeUiTest {
    queue()
    see("p1")
    see("p2")
    tabs.activate(tabs.tabs.value.first { it.top == post("p1") }.id)
    val pill = ClosedTabUndo(tabs)
    setContent { EndUndoAtNextAction(pill, tabs) }

    runOnIdle { ClearViewed(tabs, seen, ClearedUndo { pill.opened(it, Closing.Cleared) })() }
    mainClock.advanceTimeBy(UNDO_OUTLIVES_TIMER_MS)
    runOnIdle { assertNotNull(pill.pending.value) }

    runOnIdle { tabs.open(grid("c"), background = true) }
    runOnIdle { assertNull(pill.pending.value) }
  }

  @Test
  fun theClearedBatchSaysHowManyKeptPostsItCleared() {
    queue()
    see("p1")
    see("p2")
    val two = Closing.Cleared.words(assertNotNull(tabs.clearViewed(seen)))
    assertEquals("Cleared 2 kept posts", two.shown)
    assertEquals("Cleared 2 kept posts", two.spoken)
    assertEquals("Undo clear", two.undo)

    see("p3")
    assertEquals("Cleared 1 kept post", Closing.Cleared.words(assertNotNull(tabs.clearViewed(seen))).shown)
  }

  @Test
  fun theAccessibleNameCountsTheKeptPosts() {
    assertEquals("Clear viewed, 118 kept posts", clearViewedLabel(118))
    assertEquals("Clear viewed, 1 kept post", clearViewedLabel(1))
  }
}
