package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.Feed
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("queue")
class QueueSwipeTest {
  private val slop = 8f

  @Test
  fun aDeliberateSwipeIsTakenOnlyPastTwiceTheSlopBeforeOneSlopUpOrDown() {
    assertEquals(SwipeStart.Wait, swipeStart(dx = 1.5f * slop, dy = 0f, slop))
    assertEquals(SwipeStart.Take, swipeStart(dx = -2f * slop, dy = 0.9f * slop, slop))
    assertEquals(SwipeStart.Take, swipeStart(dx = 2f * slop, dy = 0f, slop))
    assertEquals(SwipeStart.LetGo, swipeStart(dx = 2f * slop, dy = slop, slop))
    assertEquals(SwipeStart.LetGo, swipeStart(dx = 0f, dy = -slop, slop))
  }

  @Test
  fun aLetGoSettlesAsThePagerDoes() {
    val width = 400f
    val fling = 400f
    fun target(offset: Float, velocity: Float, previous: Boolean = true, next: Boolean = true) =
      swipeTarget(offset, velocity, width, fling, previous, next)

    assertEquals(QueueMove.Next, target(-201f, 0f))
    assertEquals(QueueMove.Stay, target(-199f, 0f))
    assertEquals(QueueMove.Previous, target(201f, 0f))
    assertEquals(QueueMove.Next, target(-20f, -fling))
    assertEquals(QueueMove.Stay, target(-300f, fling))
    assertEquals(QueueMove.Stay, target(-300f, -fling, next = false))
    assertEquals(QueueMove.Stay, target(300f, fling, previous = false))
  }

  @Test
  fun backOnTheFirstItemsLonePostLeavesTheApp() {
    assertEquals(QueueBack.Tab, queueBack(cardUp = false, lonePost = true, previous = false))
    assertEquals(QueueBack.Previous, queueBack(cardUp = false, lonePost = true, previous = true))
    for (lonePost in listOf(true, false)) {
      for (previous in listOf(true, false)) {
        assertEquals(QueueBack.Previous, queueBack(cardUp = true, lonePost = lonePost, previous = previous), "card")
      }
    }
    assertEquals(QueueBack.Tab, queueBack(cardUp = false, lonePost = false, previous = false))
    assertEquals(QueueBack.Tab, queueBack(cardUp = false, lonePost = false, previous = true))
  }

  @Test
  fun onACardASwipeGoesBackOnlyAndOnAnItemEitherWayWithSomewhereToGo() {
    val tabs = phoneQueue()
    val upNext = noUpNext(tabs)
    val behind = Behind(tabs.activeTab, isCovered = false)
    assertEquals(SwipeWays(back = true, forward = true), swipeWays(behind, Ahead.Next(tabs.activeTab)))
    assertEquals(SwipeWays(back = false, forward = true), swipeWays(behind = null, Ahead.Sort))
    assertEquals(SwipeWays(back = false, forward = true), swipeWays(upNext.behind(), upNext.ahead()))

    upNext.forward()
    assertEquals(UpNextCard.End, upNext.card)
    val card = swipeWays(upNext.behind(), upNext.ahead())
    assertEquals(SwipeWays(back = true, forward = false), card)
    assertEquals(QueueMove.Stay, swipeTarget(-399f, -1000f, 400f, 400f, card.back, card.forward))
    assertEquals(QueueMove.Previous, swipeTarget(201f, 0f, 400f, 400f, card.back, card.forward))
    assertEquals(QueueMove.Previous, swipeTarget(20f, 1000f, 400f, 400f, card.back, card.forward))
  }

  private fun phoneQueue() = TabsController(moveRules = MoveRules.Path)

  @Test
  @Tag("heavy")
  fun startingARunOnTheShownPostChangesThePreviousPeek() = runComposeUiTest {
    val tabs = phoneQueue()
    val source = tabs.openSource("artist")
    val first = tabs.keepInto(source, "first")
    val skipped = tabs.keepInto(source, "skipped")
    val shown = tabs.keepInto(source, "shown")
    tabs.activate(shown.id)
    val upNext = noUpNext(tabs)
    val undo = ClosedTabUndo(tabs)
    var neighbours = emptyList<TabState>()
    setContent {
      QueueSwipeHost(shown, tabs = tabs, upNext = upNext, undo = undo, preload = { _, near ->
        SideEffect { neighbours = near }
        emptyMap()
      }, content = {})
    }
    runOnIdle {
      assertSame(skipped, neighbours.first())
      tabs.startKeptRun(listOf(first.id, shown.id), shown.id)
    }
    runOnIdle {
      assertSame(shown, tabs.activeTab)
      assertSame(first, neighbours.single())
    }
  }

  private fun landsOn(count: Int = 3, gesture: TouchInjectionScope.() -> Unit): Int {
    val tabs = phoneQueue()
    repeat(count - 1) { tabs.open(Route.Grid(listOf("t$it")), background = true) }
    if (count > 1) tabs.next()
    return landsOn(tabs, targetTag = "grid", gesture = gesture)
  }

  private fun landsOn(
    tabs: TabsController,
    targetTag: String = "grid",
    gesture: TouchInjectionScope.() -> Unit,
  ): Int {
    runComposeUiTest {
      setContent {
        val activeId by tabs.active.collectAsState()
        val tabList by tabs.tabs.collectAsState()
        val active = tabList.first { it.id == activeId }
        Box(Modifier.size(400.dp).testTag("host")) {
          QueueSwipeHost(
            active,
            tabs = tabs,
            upNext = noUpNext(tabs),
            undo = ClosedTabUndo(tabs),
            preload = { _, _ -> emptyMap() },
            content = {
              Box(Modifier.size(400.dp).testTag("grid").queueSwipe(enabled = true, from = active.id)) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                  Box(Modifier.height(4000.dp))
                }
              }
            },
          )
        }
      }
      onNodeWithTag(targetTag).performTouchInput(gesture)
      waitForIdle()
    }
    return tabs.tabs.value.indexOfFirst { it.id == tabs.active.value }
  }

  private fun itemAndPageAfter(
    from: Int,
    waysAt: (page: Int) -> SwipeWays = { page -> SwipeWays(back = page == 0, forward = page == 2) },
    gesture: TouchInjectionScope.() -> Unit,
  ): Pair<Int, Int> {
    val tabs = phoneQueue()
    repeat(2) { tabs.open(Route.Grid(listOf("t$it")), background = true) }
    tabs.next()
    lateinit var pager: PagerState
    runComposeUiTest {
      setContent {
        val activeId by tabs.active.collectAsState()
        val tabList by tabs.tabs.collectAsState()
        val active = tabList.first { it.id == activeId }
        pager = rememberPagerState(initialPage = from) { 3 }
        Box(Modifier.size(400.dp).testTag("host")) {
          QueueSwipeHost(
            active,
            tabs = tabs,
            upNext = noUpNext(tabs),
            undo = ClosedTabUndo(tabs),
            preload = { _, _ -> emptyMap() },
            content = {
              HorizontalPager(pager) { page ->
                Box(
                  Modifier
                    .fillMaxSize()
                    .queueSwipe(enabled = true, from = active.id, claimSideways = true, ways = waysAt(page)),
                )
              }
            },
          )
        }
      }
      onNodeWithTag("host").performTouchInput(gesture)
      waitForIdle()
    }
    return tabs.tabs.value.indexOfFirst { it.id == tabs.active.value } to pager.currentPage
  }

  @Test
  @Tag("heavy")
  fun aSwipeMovesThePagesWhileThereIsOneThatWayAndTheQueuePastThem() {
    val forward: TouchInjectionScope.() -> Unit = { swipe(Offset(width - 20f, centerY), Offset(20f, centerY), 300) }
    val back: TouchInjectionScope.() -> Unit = { swipe(Offset(20f, centerY), Offset(width - 20f, centerY), 300) }

    assertEquals(1 to 1, itemAndPageAfter(from = 0, gesture = forward))
    assertEquals(1 to 2, itemAndPageAfter(from = 1, gesture = forward))
    assertEquals(2 to 2, itemAndPageAfter(from = 2, gesture = forward))
    assertEquals(1 to 1, itemAndPageAfter(from = 2, gesture = back))
    assertEquals(0 to 0, itemAndPageAfter(from = 0, gesture = back))
  }

  @Test
  @Tag("heavy")
  fun pastTheLastPageAShortSlowDragOrAnEndThatWaitsMovesNothing() {
    val shortDrag = itemAndPageAfter(from = 2) {
      swipe(Offset(centerX, centerY), Offset(centerX - 100f, centerY), 3000)
    }
    assertEquals(1 to 2, shortDrag)

    val waiting = itemAndPageAfter(from = 2, waysAt = { SwipeWays.None }) {
      swipe(Offset(width - 20f, centerY), Offset(20f, centerY), 300)
    }
    assertEquals(1 to 2, waiting)
  }

  @Test
  @Tag("heavy")
  fun aSwipeTowardsTheStartMovesToTheNextItem() {
    assertEquals(2, landsOn { swipe(Offset(width - 20f, centerY), Offset(20f, centerY), 300) })
  }

  @Test
  @Tag("heavy")
  fun aSwipeTowardsTheEndMovesToThePreviousItem() {
    assertEquals(0, landsOn { swipe(Offset(20f, centerY), Offset(width - 20f, centerY), 300) })
  }

  @Test
  @Tag("heavy")
  fun fastSwipesReleasedFiftyMillisApartAllLand() {
    val pair = phoneQueue()
    repeat(12) { pair.open(Route.Grid(listOf("t$it")), background = true) }
    val afterTwo = landsOn(pair) {
      repeat(2) { i ->
        if (i > 0) advanceEventTime(10)
        swipe(Offset(width - 20f, centerY), Offset(20f, centerY), 40)
      }
    }
    assertEquals(2, afterTwo)

    val burst = phoneQueue()
    repeat(12) { burst.open(Route.Grid(listOf("t$it")), background = true) }
    val afterTen = landsOn(burst) {
      repeat(10) { i ->
        if (i > 0) advanceEventTime(10)
        swipe(Offset(width - 20f, centerY), Offset(20f, centerY), 40)
      }
    }
    assertEquals(10, afterTen)
  }

  @Test
  @Tag("heavy")
  fun fastSwipesStartingOnThePeekDuringASettleAllLand() {
    val pair = phoneQueue()
    repeat(12) { pair.open(Route.Grid(listOf("t$it")), background = true) }
    val afterTwo = landsOn(pair, targetTag = "host") {
      repeat(2) { i ->
        if (i > 0) advanceEventTime(10)
        swipe(Offset(width - 20f, centerY), Offset(20f, centerY), 40)
      }
    }
    assertEquals(2, afterTwo)

    val burst = phoneQueue()
    repeat(12) { burst.open(Route.Grid(listOf("t$it")), background = true) }
    val afterTen = landsOn(burst, targetTag = "host") {
      repeat(10) { i ->
        if (i > 0) advanceEventTime(10)
        swipe(Offset(width - 20f, centerY), Offset(20f, centerY), 40)
      }
    }
    assertEquals(10, afterTen)
  }

  @Test
  @Tag("heavy")
  fun aShortFlingRightAfterADragDownCloseMovesToTheNextItem() {
    val tabs = phoneQueue()
    tabs.open(Route.Grid(listOf("artist_x")), background = false)
    tabs.openLone(Route.Post("p1", "m1", listOf("artist_x"), "One"))
    val closing = tabs.activeTab
    tabs.openLone(Route.Post("p2", "m2", listOf("artist_x"), "Two"))
    val landing = tabs.activeTab
    tabs.openLone(Route.Post("p3", "m3", listOf("artist_x"), "Three"))
    tabs.activate(closing.id)
    ClosedTabUndo(tabs).dragClose(closing.id, noUpNext(tabs))
    assertEquals(landing, tabs.activeTab)
    val next = tabs.neighbour(forward = true)

    landsOn(tabs) { swipe(Offset(centerX + 80f, centerY), Offset(centerX - 80f, centerY), 100) }

    assertSame(next, tabs.activeTab)
  }

  @Test
  @Tag("heavy")
  fun aSlowDragJustPastHalfTheWidthMoves() {
    assertEquals(2, landsOn {
      val half = width / 4 + viewConfiguration.touchSlop / 2
      swipe(Offset(centerX + half, centerY), Offset(centerX - half, centerY), 3000)
    })
  }

  @Test
  @Tag("heavy")
  fun aSlowShortDragSpringsBack() {
    assertEquals(1, landsOn { swipe(Offset(centerX, centerY), Offset(centerX - 100f, centerY), 3000) })
  }

  @Test
  @Tag("heavy")
  fun twentyDiagonalScrollsMoveNothing() {
    repeat(20) { i ->
      val sideways = (if (i % 2 == 0) 1f else -1f) * (120f + 4f * i)
      val down = if (i % 4 < 2) -160f - 2f * i else 160f + 2f * i
      assertEquals(
        1,
        landsOn { swipe(Offset(centerX, centerY), Offset(centerX + sideways, centerY + down), 250) },
        "scroll $i",
      )
    }
  }

  @Test
  @Tag("heavy")
  fun aVerticalScrollMovesNothing() {
    assertEquals(1, landsOn { swipe(Offset(centerX, height - 20f), Offset(centerX, 20f), 300) })
  }

  @Test
  @Tag("heavy")
  fun aSidewaysDragShortOfTwiceTheSlopMovesNothing() {
    assertEquals(
      1,
      landsOn { swipe(Offset(centerX, centerY), Offset(centerX - 1.5f * viewConfiguration.touchSlop, centerY), 200) },
    )
  }

  @Test
  @Tag("heavy")
  fun aSidewaysPinchMovesNothing() {
    assertEquals(1, landsOn {
      pinch(
        Offset(centerX - 10f, centerY), Offset(centerX - 150f, centerY),
        Offset(centerX + 10f, centerY), Offset(centerX + 150f, centerY),
        durationMillis = 300,
      )
    })
  }

  @Test
  @Tag("heavy")
  fun aDoubleTapMovesNothing() {
    assertEquals(1, landsOn { doubleClick(Offset(centerX, centerY)) })
  }

  @Test
  @Tag("heavy")
  fun withOneItemASwipeMovesNothing() {
    assertEquals(0, landsOn(count = 1) { swipe(Offset(width - 20f, centerY), Offset(20f, centerY), 300) })
  }

  @Test
  fun eachItemIsAPaneTitledByItsPlaceInTheQueue() {
    val tabs = phoneQueue()
    tabs.open(Route.Grid(listOf("artist_x")), background = false)
    val source = tabs.activeTab
    tabs.openLone(Route.Post("p1", "m1", listOf("artist_x"), "Original"))
    val kept = tabs.activeTab

    assertEquals("Queue item 2 of 3, source Artist X", queueItemDescription(2, 3, source, null))
    assertEquals("Queue item 3 of 3, kept post from Artist X", queueItemDescription(3, 3, kept, tabs.sourceOf(kept)))
    assertEquals("Queue item 3 of 3, kept post, Original", queueItemDescription(3, 3, kept, null))
    assertEquals("Kept · from Artist X", kindLabel(kept, source))
  }

  @Test
  fun aFeedIsNamedByTheCountedItemsBeforeItWhereverItStands() {
    val tabs = phoneQueue()
    tabs.pinFeeds(listOf(Feed.Following))
    tabs.activate(tabs.tabs.value.single { it.feed == Feed.Following }.id)
    tabs.open(Route.Grid(listOf("artist_x")), background = true)
    tabs.open(Route.Grid(listOf("artist_y")), background = true)
    val all = tabs.tabs.value
    assertEquals(listOf("Browse", "Following", "Artist X", "Artist Y"), all.map { it.title })
    val feed = all[1]

    val description = queueItemDescription(countedPosition(all, 1), countedItems(all), feed, null)

    assertEquals("Queue, feed Following, after 1 item", description)
    tabs.showAtStart(feed.id)
    val moved = tabs.tabs.value
    assertEquals(
      "Queue, feed Following, first",
      queueItemDescription(countedPosition(moved, 0), countedItems(moved), feed, null),
    )
  }
}
