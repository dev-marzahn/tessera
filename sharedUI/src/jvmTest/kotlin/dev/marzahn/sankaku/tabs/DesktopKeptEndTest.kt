package dev.marzahn.sankaku.tabs

import androidx.compose.material3.Text
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.marzahn.sankaku.EndCardOr
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.shell.BackOverrides
import dev.marzahn.sankaku.ui.Messages
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Tag
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("queue")
class DesktopKeptEndTest {
  private val tabs = TabsController()
  private val upNext = noUpNext(tabs)
  private val seen = SeenStore(InMemoryTextFile())
  private val overrides = BackOverrides()
  private var queueListOpened = 0

  init {
    startKoin {
      modules(
        module {
          single { tabs }
          single<TabPosts> { TabPosts.None }
          single { PrivacySettings(InMemoryTextFile()) }
          single { ClearViewed(tabs, seen, ClearedUndoOnTopLine(ClosedTabUndo(tabs), Messages())) }
        },
      )
    }
  }

  @AfterTest
  fun stop() {
    stopKoin()
  }

  private val navigator = TabsNavigator(tabs)

  private fun ComposeUiTest.showDesktop() {
    setContent {
      SankakuTheme {
        EndCardOr(
          upNext,
          openQueueList = { queueListOpened++ },
          overrides = overrides,
          leftovers = EndLeftoverSources(seen),
        ) {
          Text("the tab")
        }
      }
    }
    waitForIdle()
  }

  private fun ComposeUiTest.back() {
    runOnIdle { overrides.backOr(navigator::goBack) }
    waitForIdle()
  }

  private fun ComposeUiTest.startARunOnTheEndCardMovedOnTo(row: String): TabState {
    showDesktop()
    upNext.cycle(forward = true)
    waitForIdle()
    assertEquals(UpNextCard.End, upNext.card)
    val last = tabs.activeTab
    onNodeWithText(row).performClick()
    waitForIdle()
    assertNull(upNext.card)
    assertNotNull(tabs.keptPlace())
    return last
  }

  private fun ComposeUiTest.assertTheEndCardOver(last: TabState) {
    onNodeWithText("You've reached the end").assertExists()
    assertEquals(UpNextCard.End, upNext.card)
    assertEquals(last.id, tabs.activeTab.id)
    assertNull(tabs.keptPlace())
  }

  @Test
  fun backFromTheSecondPostOfARunStartedOnTheEndCardShowsTheEndCard() = runComposeUiTest {
    keptPostsThenALastSource()
    val last = startARunOnTheEndCardMovedOnTo("2 kept posts not seen")
    upNext.cycle(forward = true)
    waitForIdle()
    assertEquals(2 to 2, tabs.keptPlace())

    back()

    assertTheEndCardOver(last)
  }

  @Test
  fun aFindOpenedFromAPostOfTheRunGoesBackToThePost() = runComposeUiTest {
    keptPostsThenALastSource()
    startARunOnTheEndCardMovedOnTo("2 kept posts not seen")
    val post = tabs.activeTab
    navigator.goTo(Route.Grid(listOf("tag_t")))
    waitForIdle()

    back()

    assertNull(upNext.card)
    assertEquals(post.id, tabs.activeTab.id)
    assertNotNull(tabs.keptPlace())
  }

  @Test
  fun aRunStartedFromTheQueuePageOffersNoBackOnItsFirstPost() = runComposeUiTest {
    val kept = keptPostsThenALastSource()
    tabs.startKeptRun(kept.map { it.id }, kept.first().id)
    showDesktop()

    assertFalse(overrides.active)
    assertNotNull(tabs.keptPlace())
  }

  @Test
  fun closingTheEndCardsTabDuringTheRunTakesItsBackAway() = runComposeUiTest {
    keptPostsThenALastSource()
    val last = startARunOnTheEndCardMovedOnTo("2 kept posts not seen")
    assertTrue(overrides.active)

    runOnIdle { tabs.close(last.id) }
    waitForIdle()

    assertFalse(overrides.active)
    assertNotNull(tabs.keptPlace())
    assertNull(upNext.card)
  }

  private fun keptPostsThenALastSource(): List<TabState> {
    val source = tabs.openSource("artist_a")
    val kept = listOf("p1", "p2").map { tabs.keepInto(source, it) }
    tabs.activate(tabs.openSource("last", shown = true).id)
    return kept
  }

  private fun ComposeUiTest.moveOnToTheKeptEnd() {
    repeat(2) { upNext.cycle(forward = true) }
    waitForIdle()
    assertEquals(UpNextCard.KeptEnd, upNext.card)
  }

  @Test
  fun toTheQueueOpensTheDesktopQueueList() = runComposeUiTest {
    val kept = keptPostsThenALastSource()
    tabs.startKeptRun(kept.map { it.id }, kept.first().id)
    showDesktop()
    moveOnToTheKeptEnd()

    onNodeWithText(TO_THE_QUEUE).performClick()
    waitForIdle()

    assertEquals(1, queueListOpened)
    assertNull(upNext.card)
    assertNull(tabs.keptPlace())
  }

  @Test
  fun backOnTheKeptEndOfARunStartedOnTheEndCardReturnsToIt() = runComposeUiTest {
    keptPostsThenALastSource()
    showDesktop()
    upNext.cycle(forward = true)
    waitForIdle()
    val last = tabs.activeTab
    onNodeWithText("2 kept posts not seen").performClick()
    waitForIdle()
    assertNotNull(tabs.keptPlace())
    moveOnToTheKeptEnd()

    runOnIdle { assertTrue(overrides.back()) }
    waitForIdle()

    assertEquals(UpNextCard.End, upNext.card)
    assertEquals(last.id, tabs.activeTab.id)
    assertNull(tabs.keptPlace())
  }

  @Test
  fun backOnTheKeptEndOfAnyOtherRunLeavesTheCard() = runComposeUiTest {
    val kept = keptPostsThenALastSource()
    tabs.startKeptRun(kept.map { it.id }, kept.first().id)
    showDesktop()
    moveOnToTheKeptEnd()

    runOnIdle { assertTrue(overrides.back()) }
    waitForIdle()

    assertNull(upNext.card)
    assertNull(tabs.keptPlace())
    onNodeWithText("the tab").assertExists()
  }
}
