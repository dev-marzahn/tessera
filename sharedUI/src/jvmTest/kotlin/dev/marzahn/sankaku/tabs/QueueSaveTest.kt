package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.snapshots.Snapshot
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.Feed
import dev.marzahn.sankaku.data.BooksPlace
import dev.marzahn.sankaku.data.GridPlace
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.queue.SeenStore
import java.lang.reflect.Modifier
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class QueueSaveTest {
  private val sources = (0 until 300).map { Route.Grid(listOf("artist_$it")) }

  private val store = RecordingTabStateStore(
    SavedTabs(activeIndex = 0, tabs = sources.mapIndexed { i, route -> SavedTab("tab$i", listOf(route)) }),
  )

  private fun TestScope.queue(): TabsController =
    TabsController(store, inTheBackgroundOnTheTestThread()).also { runCurrent() }

  private fun TestScope.settle() {
    Snapshot.sendApplyNotifications()
    advanceTimeBy(TabsController.SAVE_DELAY + 100.milliseconds)
  }

  private fun TabsController.item(index: Int) = tabs.value[index]

  private fun TabsController.touch(index: Int) {
    item(index).markTouched(sources[index])
  }

  private fun rebuiltSinceLastSave(): List<Int> {
    val (before, after) = store.saves.takeLast(2)
    return after.tabs.indices.filter { after.tabs[it] !== before.tabs[it] }
  }

  @Test
  fun aChangeToOneItemRebuildsOnlyThatItemsSavedForm() = runTest {
    val queue = queue()
    queue.touch(0)
    settle()
    queue.touch(120)
    settle()

    assertEquals(listOf(120), rebuiltSinceLastSave())
    assertEquals(true, store.saves.last().tabs[120].gridTouched)
  }

  @Test
  fun aBackStackChangeRebuildsOnlyThatItemAndSavesItsRoutes() = runTest {
    val queue = queue()
    queue.touch(0)
    settle()
    val moved = Route.Grid(listOf("artist_70", "blue_sky"))
    queue.item(70).replaceTop(moved)
    settle()

    assertEquals(listOf(70), rebuiltSinceLastSave())
    assertEquals(listOf<Route>(moved), store.saves.last().tabs[70].routes)
  }

  @Test
  fun onlyTheFirstSaveIsSkippedWhenItMatchesTheLaunchState() = runTest {
    val queue = queue()
    settle()
    assertTrue(store.saves.isEmpty())

    queue.item(7).reportPlace(sources[7], GridPlace("p1"))
    settle()
    queue.item(7).reportPlace(sources[7], null)
    settle()

    assertEquals(listOf(GridPlace("p1"), null), store.saves.map { it.tabs[7].place })
  }

  @Test
  fun eachKindOfQueueChangeIsSavedAfterDebounceAndABurstWritesOnce() = runTest {
    var now = Instant.parse("2026-12-01T12:00:00Z")
    val clock = object : Clock {
      override fun now() = now
    }
    val recording = RecordingTabStateStore()
    val queue = TabsController(recording, inTheBackgroundOnTheTestThread(), clock = clock)
    runCurrent()

    queue.open(Route.Grid(listOf("artist_a")), background = false)
    advanceTimeBy(TabsController.SAVE_DELAY - 100.milliseconds)
    assertEquals(0, recording.saves.size)
    advanceTimeBy(200.milliseconds)
    assertEquals(1, recording.saves.size)
    assertTrue(recording.saves.last().tabs.any { it.routes == listOf(Route.Grid(listOf("artist_a"))) })

    val place = GridPlace("p1", "c1", 2, 1_700_000_000)
    val source = queue.activeTab
    source.reportPlace(Route.Grid(listOf("artist_a")), place)
    advanceTimeBy(TabsController.SAVE_DELAY + 100.milliseconds)
    assertEquals(2, recording.saves.size)
    assertEquals(place, recording.saves.last().tabs.single { it.id == source.id.value }.place)

    val post = Route.Post("p1", "m1", listOf("artist_a"))
    queue.openInBlock(listOf(post))
    advanceTimeBy(TabsController.SAVE_DELAY + 100.milliseconds)
    assertEquals(3, recording.saves.size)
    val kept = queue.tabs.value.single { it.top == post }
    assertEquals(kept.id.value, recording.saves.last().tabs.single { it.id == kept.id.value }.id)

    queue.move(0, 1)
    advanceTimeBy(TabsController.SAVE_DELAY + 100.milliseconds)
    assertEquals(4, recording.saves.size)
    assertEquals(queue.tabs.value.map { it.id.value }, recording.saves.last().tabs.map { it.id })

    queue.activate(kept.id)
    advanceTimeBy(TabsController.SAVE_DELAY + 100.milliseconds)
    assertEquals(5, recording.saves.size)

    queue.movedOn()
    advanceTimeBy(TabsController.SAVE_DELAY + 100.milliseconds)
    assertEquals(6, recording.saves.size)
    assertEquals(true, recording.saves.last().tabs.single { it.id == kept.id.value }.later)

    val seen = SeenStore(InMemoryTextFile(), clock = clock)
    now += 1000.milliseconds
    seen.record("p1", "m1")
    queue.clearViewed(seen)
    advanceTimeBy(TabsController.SAVE_DELAY + 100.milliseconds)
    assertEquals(7, recording.saves.size)
    assertTrue(recording.saves.last().tabs.none { it.id == kept.id.value })

    val closed = queue.close(source.id)!!
    advanceTimeBy(TabsController.SAVE_DELAY + 100.milliseconds)
    assertEquals(8, recording.saves.size)
    assertEquals(place, recording.saves.last().closed.last().members.single().place)

    queue.reopen(closed)
    advanceTimeBy(TabsController.SAVE_DELAY + 100.milliseconds)
    assertEquals(9, recording.saves.size)
    assertEquals(
      place,
      recording.saves.last().tabs.single { it.routes == listOf(Route.Grid(listOf("artist_a"))) }.place,
    )

    val beforeBurst = recording.saves.size
    repeat(10) { i ->
      queue.open(Route.Grid(listOf("burst_$i")), background = true)
      advanceTimeBy(100.milliseconds)
    }
    assertEquals(beforeBurst, recording.saves.size)
    advanceTimeBy(TabsController.SAVE_DELAY + 100.milliseconds)
    assertEquals(beforeBurst + 1, recording.saves.size)
    assertTrue(recording.saves.last().tabs.any { it.routes == listOf(Route.Grid(listOf("burst_9"))) })
  }

  @Test
  fun lazyBackStackAndGridCreatedAfterBaseSnapshotDoNotCrashOffThreadRead() {
    val before = Instant.parse("2026-12-01T12:00:00Z")
    val after = Instant.parse("2026-12-01T12:05:00Z")
    val post = Route.Post("p1", "m1", listOf("artist_a"))
    val grid = Route.Grid(listOf("artist_a"))
    val postTab = TabState(TabId("post"), listOf(post), touched = before)
    val gridTab = TabState(TabId("grid"), listOf(grid), touched = before)
    Snapshot.sendApplyNotifications()

    val base = Snapshot.global { Snapshot.takeSnapshot() }
    try {
      postTab.backStack.add(grid)
      postTab.openedFrom = TabId("opener")
      postTab.closedSource = listOf("artist_a")
      postTab.touch(after)
      gridTab.reportPlace(grid, GridPlace("p1"))
      gridTab.reportMosaic(grid, QueueMosaic(listOf(QueueThumb("m1")), posts = 1))
      gridTab.markTouched(grid)
      Snapshot.sendApplyNotifications()

      val savedPost = base.enter { postTab.savedForm }
      val savedGrid = base.enter { gridTab.savedForm }

      assertEquals(listOf<Route>(post), savedPost.routes)
      assertEquals(null, savedPost.openedFrom)
      assertEquals(null, savedPost.closedSource)
      assertEquals(before.epochSeconds, savedPost.touched)
      assertEquals(null, savedGrid.place)
      assertEquals(null, savedGrid.mosaic)
      assertEquals(null, savedGrid.gridTouched)
    } finally {
      base.dispose()
    }
  }

  @Test
  fun unchangedSavedStateDoesNotRewriteTheStore() = runTest {
    val queue = queue()
    queue.item(7).reportPlace(sources[7], GridPlace("p1"))
    settle()
    assertEquals(1, store.saves.size)

    queue.activate(queue.active.value)
    settle()
    assertEquals(1, store.saves.size)

    queue.item(7).reportPlace(sources[7], GridPlace("p2"))
    queue.item(7).reportPlace(sources[7], GridPlace("p1"))
    settle()
    assertEquals(1, store.saves.size)
  }

  @Test
  fun aSnapshotReadFailureDoesNotStopLaterSaves() = runTest {
    val base = inTheBackgroundOnTheTestThread()
    val delegate = coroutineContext[ContinuationInterceptor] as CoroutineDispatcher
    var failNext = true
    val flakySnapshotThread = object : CoroutineDispatcher() {
      override fun dispatch(context: CoroutineContext, block: Runnable) {
        if (failNext) {
          failNext = false
          error("transient snapshot failure")
        }
        delegate.dispatch(context, block)
      }
    }
    val recording = RecordingTabStateStore()
    val queue = TabsController(
      recording,
      TabsBackground(base.scope, flakySnapshotThread),
    )
    runCurrent()

    queue.open(Route.Grid(listOf("first")), background = false)
    settle()
    assertTrue(recording.saves.isEmpty())

    queue.open(Route.Grid(listOf("second")), background = false)
    settle()
    assertEquals(1, recording.saves.size)
    assertTrue(recording.saves.last().tabs.any { it.routes == listOf(Route.Grid(listOf("second"))) })
  }

  @Test
  fun everyPublicMutatorThatChangesSavedStateReachesTheStore() = runTest {
    var now = Instant.parse("2026-12-01T12:00:00Z")
    val clock = object : Clock {
      override fun now() = now
    }
    val recording = RecordingTabStateStore()
    val queue = TabsController(recording, inTheBackgroundOnTheTestThread(), clock = clock)
    runCurrent()

    val coveredController = mutableSetOf<String>()
    val coveredTabState = mutableSetOf<String>()
    fun checkSaved(method: String, tabState: Boolean = false, action: () -> Unit) {
      val before = queue.saved()
      now += 1000.milliseconds
      action()
      val after = queue.saved()
      assertNotEquals(before, after, "$method must change saved state")
      settle()
      assertEquals(after, recording.saves.last(), "$method must reach the store")
      if (tabState) coveredTabState += method else coveredController += method
    }

    val artistA = Route.Grid(listOf("artist_a"))
    val artistB = Route.Grid(listOf("artist_b"))
    val post1 = Route.Post("p1", "m1", listOf("artist_a"))
    val post2 = Route.Post("p2", "m2", listOf("artist_a"))

    checkSaved("open") { queue.open(artistA, background = false) }
    checkSaved("open") { queue.open(artistB, background = true) }
    checkSaved("openNewTab") { queue.openNewTab() }
    checkSaved("closeBack") { queue.closeBack(queue.active.value)!! }
    checkSaved("showBrowse") { queue.showBrowse() }
    checkSaved("search") { queue.search(Route.Grid(listOf("artist_c"))) }
    checkSaved("changeSetting") { queue.changeSetting(Route.Grid(listOf("order:popularity", "artist_c"))) }
    checkSaved("reportPlace", tabState = true) {
      queue.activeTab.reportPlace(queue.activeTab.top as Route.Grid, GridPlace("p9"))
    }
    checkSaved("reportMosaic", tabState = true) {
      queue.activeTab.reportMosaic(queue.activeTab.top as Route.Grid, QueueMosaic(listOf(QueueThumb("m9")), posts = 3))
    }
    checkSaved("reportPreview", tabState = true) {
      queue.activeTab.reportPreview(
        queue.activeTab.top as Route.Grid,
        SourcePreview(listOf(QueueThumb("m9")), about = 3),
      )
    }
    checkSaved("markTouched", tabState = true) {
      val bTab = queue.tabs.value.first { it.top == artistB }
      bTab.markTouched(artistB)
    }
    checkSaved("openInBlock") { queue.openInBlock(listOf(post1)) }
    checkSaved("openLone") { queue.openLone(post2) }
    checkSaved("loadedTitle") { queue.loadedTitle(post2, "Title 2") }
    checkSaved("forgetTitles") { queue.forgetTitles() }
    checkSaved("movedOn") { queue.movedOn() }
    val post2Id = queue.tabs.value.first { it.top == post2 }.id
    checkSaved("keepAgain") { queue.keepAgain(post2Id) }
    val reupload = Route.Post("p2-again", "m2-again", emptyList())
    queue.openInBlock(listOf(reupload))
    val reuploadId = queue.tabs.value.first { it.top == reupload }.id
    checkSaved("foldIntoKept") { queue.foldIntoKept(reuploadId, post2Id) }
    checkSaved("activate") { queue.activate(queue.tabs.value.first().id) }
    checkSaved("next") { queue.next() }
    checkSaved("previous") { queue.previous() }
    checkSaved("previousOrWrapToLast") { queue.previousOrWrapToLast() }
    checkSaved("backToPrevious") { queue.backToPrevious() }
    checkSaved("wrapToFirst") { queue.wrapToFirst() }
    checkSaved("jumpTo") { queue.jumpTo(queue.tabs.value.last().id) }
    checkSaved("backFromJump") { queue.backFromJump(queue.active.value) }
    checkSaved("jumpTo") { queue.jumpTo(queue.tabs.value.last().id) }
    checkSaved("backReturn") { queue.backReturn(queue.active.value) }
    checkSaved("showAtStart") { queue.showAtStart(queue.tabs.value.last().id) }
    checkSaved("move") { queue.move(0, 1) }
    checkSaved("moveInLine") { queue.moveInLine(queue.tabs.value.last().id, queue.tabs.value.first().id) }
    checkSaved("moveToEnd") { queue.moveToEnd(queue.tabs.value.first().id) }
    checkSaved("backToStart") { queue.backToStart(gOnly = false) }
    checkSaved("touch") { queue.touch(queue.tabs.value.last().id) }
    checkSaved("touchActive") { queue.touchActive() }
    checkSaved("openBooks") { queue.openBooks(Route.Books(listOf("maid"))) }
    checkSaved("pinFeeds") { queue.pinFeeds(listOf(Feed.Following)) }
    val toClose = queue.tabs.value.first { queue.canClose(it) }.id
    lateinit var closed: ClosedTab
    checkSaved("close") { closed = queue.close(toClose)!! }
    checkSaved("reopen") { queue.reopen(closed) }
    checkSaved("close") { closed = queue.close(queue.tabs.value.first { queue.canClose(it) }.id)!! }
    checkSaved("keepForLater") { queue.keepForLater(closed) }
    checkSaved("closeAll") { queue.closeAll(queue.tabs.value.filter(queue::canClose).take(2).map { it.id }) }
    checkSaved("reopenClosed") { queue.reopenClosed() }
    val seen = SeenStore(InMemoryTextFile(), clock = clock)
    now += 1000.milliseconds
    seen.record("p1", "m1")
    checkSaved("clearViewed") { queue.clearViewed(seen) }
    checkSaved("forgetClosed") { queue.forgetClosed() }
    checkSaved("clearAll") { queue.clearAll() }

    val nonSavingController = setOf(
      "awaitNextAction",
      "backLeavesTheRun",
      "backReturnOf",
      "backStep",
      "blockPlace",
      "canClose",
      "duplicateTabs",
      "endKeptRun",
      "everyKeptPostViewed",
      "exactSourceFor",
      "favouritedTabs",
      "findsOf",
      "indexOfLone",
      "indexOfPost",
      "isFeedItem",
      "jumpedFrom",
      "keptBookSeen",
      "keptBooks",
      "keptFrom",
      "keptPlace",
      "keptPostSeen",
      "keptPostsForLater",
      "keptPostsLeftToView",
      "keptPostsOf",
      "keptRunKind",
      "keptRunOver",
      "keptTally",
      "neighbour",
      "openPosts",
      "openerOf",
      "otherTabs",
      "queuePositionOf",
      "queuePositions",
      "reachedAgain",
      "runEndCard",
      "runEndCardBehind",
      "runProgress",
      "seenFromBooks",
      "seenFromGrid",
      "sourceFor",
      "sourceOf",
      "startKeptRun",
      "startLaterRun",
      "startUnseenRun",
      "tabsToTheRight",
      "viewedKeptPosts",
    )
    assertTrue((coveredController intersect nonSavingController).isEmpty())
    assertEquals(coveredController + nonSavingController, publicMethodsOf(TabsController::class.java))

    val books = Route.Books()
    queue.open(books, background = false)
    checkSaved("reportBooksPlace", tabState = true) {
      queue.activeTab.reportBooksPlace(books, BooksPlace("book-b1", page = 3))
    }

    val nonSavingTabState = setOf(
      "allContents",
      "booksPlaceFor",
      "clear",
      "clearEntry",
      "coverChrome",
      "describe",
      "entryOwner",
      "isTouched",
      "keepLastShown",
      "placeFor",
      "seenSinceKept",
      "topContents",
      "viewedSinceKept",
    )
    assertTrue((coveredTabState intersect nonSavingTabState).isEmpty())
    assertEquals(coveredTabState + nonSavingTabState, publicMethodsOf(TabState::class.java))
  }

  @Test
  fun pinFeedsNoOpLeavesOrderAndRevisionAlone() {
    val queue = TabsController()
    queue.open(Route.Grid(listOf("artist_a")), background = true)
    val beforeOrder = queue.tabs.value.map { it.id }
    val beforeRevision = queue.revision.value

    queue.pinFeeds(emptyList())
    assertEquals(beforeOrder, queue.tabs.value.map { it.id })
    assertEquals(beforeRevision, queue.revision.value)

    queue.pinFeeds(listOf(Feed.Following))
    val pinnedOrder = queue.tabs.value.map { it.id }
    val pinnedRevision = queue.revision.value

    queue.pinFeeds(listOf(Feed.Following))
    assertEquals(pinnedOrder, queue.tabs.value.map { it.id })
    assertEquals(pinnedRevision, queue.revision.value)
  }

  @Test
  fun pinFeedsForAlreadyPresentFeedUpdatesPinnedAndTrimsBackStack() = runTest {
    val followingRoute = Route.Grid(listOf(Feed.Following.tag))
    val recording = RecordingTabStateStore(
      SavedTabs(
        activeIndex = 0,
        tabs = listOf(SavedTab("feed", listOf(followingRoute))),
      ),
    )
    val queue = TabsController(recording, inTheBackgroundOnTheTestThread())
    runCurrent()
    val feedTab = queue.tabs.value.single()
    assertFalse(queue.isFeedItem(feedTab))
    val beforeRevision = queue.revision.value

    queue.pinFeeds(listOf(Feed.Following))
    assertTrue(queue.isFeedItem(feedTab))
    assertEquals(listOf(feedTab.id), queue.tabs.value.map { it.id })
    assertEquals(beforeRevision, queue.revision.value)
    settle()
    assertTrue(recording.saves.isEmpty())

    val trimmedStore = RecordingTabStateStore(
      SavedTabs(
        activeIndex = 0,
        tabs = listOf(SavedTab("feed", listOf(Route.Grid(listOf("artist_a")), followingRoute))),
      ),
    )
    val trimmedQueue = TabsController(trimmedStore, inTheBackgroundOnTheTestThread())
    runCurrent()
    val stackedFeed = trimmedQueue.tabs.value.single()
    assertFalse(trimmedQueue.isFeedItem(stackedFeed))
    val stackedRevision = trimmedQueue.revision.value

    trimmedQueue.pinFeeds(listOf(Feed.Following))
    assertTrue(trimmedQueue.isFeedItem(stackedFeed))
    assertEquals(1, stackedFeed.backStackSize)
    assertNotEquals(stackedRevision, trimmedQueue.revision.value)
    settle()
    assertEquals(1, trimmedStore.saves.size)
    assertEquals(listOf<Route>(followingRoute), trimmedStore.saves.last().tabs.single().routes)
  }

  private fun publicMethodsOf(cls: Class<*>): Set<String> = cls.declaredMethods
    .asSequence()
    .filter { Modifier.isPublic(it.modifiers) && !Modifier.isStatic(it.modifiers) && !it.isSynthetic && !it.isBridge }
    .map { it.name.substringBefore('-') }
    .filter { name ->
      '$' !in name &&
        !name.startsWith("get") &&
        !name.startsWith("set") &&
        name != "equals" &&
        name != "hashCode" &&
        name != "toString"
    }
    .toSet()
}
