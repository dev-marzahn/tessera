package dev.marzahn.sankaku.tabs

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.height
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.GridPlace
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.queue.TodayStore
import dev.marzahn.sankaku.ui.Message
import dev.marzahn.sankaku.ui.Messages
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.datetime.TimeZone
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
@Tag("queue")
class SeenHistoryLoadingTest {
  private val keptAt = Instant.parse("2026-11-14T12:00:00Z")
  private var now = keptAt
  private val clock = object : Clock {
    override fun now() = now
  }
  private val tabs = TabsController(clock = clock)
  private val today = TodayStore(InMemoryTextFile(), clock, { TimeZone.UTC })
  private val scope = CoroutineScope(SupervisorJob())
  private val reading = TestCoroutineScheduler()

  @AfterTest
  fun tearDown() = scope.cancel()

  private fun historyStillLoading(vararg seenPosts: String): SeenStore {
    val seenAt = (keptAt + 1.minutes).epochSeconds
    val posts = seenPosts.joinToString(",") { """{"i":"$it","t":$seenAt}""" }
    val file = InMemoryTextFile("""{"version":1,"pruned":$seenAt,"posts":[$posts]}""")
    now = keptAt + 2.minutes
    return SeenStore(file, clock, scope, io = StandardTestDispatcher(reading))
  }

  private fun ComposeUiTest.loadEnds() {
    reading.runCurrent()
    waitForIdle()
  }

  private fun keepTwo(): TabState {
    val source = tabs.openSource("artist_x", shown = true)
    source.reportPlace(source.top as Route.Grid, GridPlace("p1", "c1", 0, index = 0))
    tabs.keepInto(source, "p1")
    tabs.keepInto(source, "p2")
    return source
  }

  @Test
  @Tag("heavy")
  fun theQueuePageShowsKeptPostsBeforeItKnowsWhichWereSeen() = runComposeUiTest {
    keepTwo()
    val seen = historyStillLoading("p1")
    setContent { SankakuTheme { PhoneQueuePage(tabs, seen = seen, today = today) } }

    onNodeWithContentDescription("2 kept").assertExists()
    onNodeWithText("Unseen", substring = true).assertDoesNotExist()
    onNodeWithContentDescription("Clear viewed").assertIsNotEnabled()
    onNodeWithContentDescription("gone through today", substring = true).assertDoesNotExist()
    onNodeWithContentDescription("seen today", substring = true).assertDoesNotExist()

    loadEnds()

    onNodeWithContentDescription("1 seen · 1 not seen").assertExists()
    onNodeWithText("Unseen · 1").assertExists()
    onNodeWithContentDescription(clearViewedLabel(1)).assertIsEnabled()
    onNodeWithContentDescription("1 kept post gone through today").assertExists()
    onNodeWithContentDescription("1 post seen today").assertExists()
  }

  @Test
  @Tag("heavy")
  fun aFoldWithLaterPostsStillSaysHowManyAreKept() = runComposeUiTest {
    keepTwo()
    tabs.tabs.value.last().markLater()
    val seen = historyStillLoading("p1")
    setContent { SankakuTheme { PhoneQueuePage(tabs, seen = seen) } }

    onNodeWithContentDescription("2 kept").assertExists()

    loadEnds()

    onNodeWithContentDescription("1 later · 1 seen").assertExists()
  }

  @Test
  @Tag("heavy")
  fun goThroughKeptStaysInPlaceUntilItKnowsWhereToStart() = runComposeUiTest {
    keepTwo()
    val seen = historyStillLoading("p1")
    setContent { SankakuTheme { PhoneQueuePage(tabs, seen = seen) } }
    onNodeWithText("Kept · 2").performClick()

    onNodeWithText("Go through kept · 2").assertIsNotEnabled()

    loadEnds()
    onNodeWithText("Go through kept · 2").assertIsEnabled().performClick()

    assertEquals("p2", (tabs.activeTab.top as Route.Post).id)
  }

  @Test
  @Tag("heavy")
  fun clearViewedLeavesThePageWhenNothingTurnsOutViewed() = runComposeUiTest {
    keepTwo()
    val seen = historyStillLoading()
    setContent { SankakuTheme { PhoneQueuePage(tabs, seen = seen) } }
    onNodeWithContentDescription("Clear viewed").assertExists()

    loadEnds()

    onNodeWithContentDescription("Clear viewed", substring = true).assertDoesNotExist()
  }

  @Test
  @Tag("heavy")
  fun theEndCardShowsLaterPostsBeforeItKnowsWhichWereSeen() = runComposeUiTest {
    keepTwo()
    tabs.tabs.value.last().markLater()
    val upNext = atTheEnd()
    val seen = historyStillLoading()
    setContent { SankakuTheme { UpNextCardView(state = upNext, leftovers = EndLeftoverSources(seen)) } }

    onNodeWithContentDescription("1 for later", substring = true).assertExists()
    onNodeWithContentDescription("not seen", substring = true).assertDoesNotExist()

    loadEnds()

    onNodeWithContentDescription("1 for later", substring = true).assertExists()
    onNodeWithContentDescription("1 kept post not seen", substring = true).assertExists()
  }

  private fun atTheEnd(): UpNextState {
    val last = tabs.openSource("last", shown = true)
    last.reportPlace(last.top as Route.Grid, GridPlace("p3", "c1", 0, index = 0))
    tabs.activate(last.id)
    return noUpNext(tabs).also {
      it.forward()
      assertEquals(UpNextCard.End, it.card)
    }
  }

  @Test
  @Tag("heavy")
  fun theEndCardSaysNothingAboutWhatWaitsUntilItKnows() = runComposeUiTest {
    keepTwo()
    val upNext = atTheEnd()
    val seen = historyStillLoading("p1")
    setContent { SankakuTheme { UpNextCardView(state = upNext, leftovers = EndLeftoverSources(seen)) } }

    onNodeWithText("Nothing else is waiting.").assertDoesNotExist()
    onNodeWithContentDescription("not seen", substring = true).assertDoesNotExist()

    loadEnds()

    onNodeWithContentDescription("1 kept post not seen", substring = true).assertExists()
  }

  @Test
  @Tag("heavy")
  fun theDesktopChipSaysOnlyHowManyAreKeptUntilItKnows() = runComposeUiTest {
    val source = keepTwo()
    val seen = historyStillLoading("p1")
    setContent { SankakuTheme { BlockChip(source.id, onOpen = {}, tabs, seen) } }

    onNodeWithContentDescription("Artist X, 2 kept").assertExists()

    loadEnds()

    onNodeWithContentDescription("Artist X, 2 kept, 1 left").assertExists()
  }

  @Test
  @Tag("heavy")
  fun aQueueThatWasAlreadyDoneDoesntSaySoAgainAfterTheLoad() = runComposeUiTest {
    keepTwo()
    val seen = historyStillLoading("p1", "p2")
    val messages = Messages()
    val shown = mutableListOf<Message>()
    val clearViewed = ClearViewed(tabs, seen, ClearedUndo {})
    setContent {
      LaunchedEffect(messages) { messages.messages.collect { shown += it } }
      LeavingBlockMessages(BlockOffer(), SnackbarHostState(), afterAction = {}, tabs, seen, clearViewed, messages)
    }
    waitForIdle()
    loadEnds()

    tabs.activate(tabs.tabs.value.first().id)
    waitForIdle()

    assertEquals(emptyList(), shown)
  }

  @Test
  fun clearViewedDoesNothingUntilItKnowsWhatWasViewed() {
    keepTwo()
    tabs.tabs.value.last().markLater()
    val seen = historyStillLoading("p1")
    val clearViewed = ClearViewed(tabs, seen, ClearedUndo {})

    assertEquals(0, clearViewed())
    assertNull(clearViewed.status())

    reading.runCurrent()

    assertEquals(2, clearViewed.status()?.count)
    assertEquals(2, clearViewed())
  }

  @Test
  fun aPostSeenDuringTheLoadGetsItsMarkWithTheStoredOnes() {
    val source = keepTwo()
    val seen = historyStillLoading("p2")
    seen.record("p1", null)

    assertFalse(tabs.keptPostSeen("p1", seen))
    assertFalse(tabs.seenFromGrid(source, "p1", seen))

    reading.runCurrent()

    assertTrue(tabs.keptPostSeen("p1", seen))
    assertTrue(tabs.seenFromGrid(source, "p1", seen))
    assertTrue(tabs.seenFromGrid(source, "p2", seen))
  }

  @Test
  @Tag("heavy")
  fun theSwitchersQueueListSaysNothingIsLeftToSeeUntilItKnows() = runComposeUiTest {
    val source = keepTwo()
    val seen = historyStillLoading("p1")
    setContent {
      SankakuTheme {
        TabSwitcher(
          open = true,
          onClose = {},
          list = true,
          controller = tabs,
          tabPosts = TabPosts.None,
          privacy = PrivacySettings(InMemoryTextFile()),
          seen = seen,
          clearViewed = ClearViewed(tabs, seen, ClearedUndo {}),
        )
      }
    }
    val head = onNodeWithTag(queueListRowTag(source.id), useUnmergedTree = true)
    val bar = onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo(0.5f, 0f..1f)), useUnmergedTree = true)

    val items = countedItems(tabs.tabs.value)
    onNodeWithTag(QUEUE_LIST_COUNT_TAG, useUnmergedTree = true).assertTextEquals("$items items")
    onNodeWithText("left", substring = true, useUnmergedTree = true).assertDoesNotExist()
    head.assert(hasContentDescription("left", substring = true).not())
    bar.assertDoesNotExist()
    onNodeWithText("Clear viewed", substring = true).assertDoesNotExist()
    val heightWhileLoading = head.getUnclippedBoundsInRoot().height

    loadEnds()

    onNodeWithText("1 kept left", substring = true, useUnmergedTree = true).assertExists()
    head.assert(hasContentDescription("1 of 2 left", substring = true))
    bar.assertExists()
    onNodeWithText("Clear viewed · 1").assertExists()
    assertEquals(heightWhileLoading, head.getUnclippedBoundsInRoot().height)
  }
}
