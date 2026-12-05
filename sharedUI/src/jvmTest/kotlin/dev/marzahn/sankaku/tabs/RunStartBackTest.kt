package dev.marzahn.sankaku.tabs

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TestTimeSource

@OptIn(ExperimentalTestApi::class)
class RunStartBackTest {
  private val time = TestTimeSource()
  private val tabs = TabsController()
  private val privacy = PrivacySettings(InMemoryTextFile())
  private val deck = SortDeck(tabs, ClosedTabUndo(tabs))
  private val upNext = noUpNext(tabs, privacy, deck)
  private val start = queueStart(tabs, privacy, time, deck = deck, upNext = upNext)
  private val seen = SeenStore(InMemoryTextFile())

  private fun keptPosts(): List<TabState> {
    val source = tabs.openSource("artist_a")
    val kept = listOf("p1", "p2").map { tabs.keepInto(source, it) }
    tabs.activate(tabs.openSource("last", shown = true).id)
    return kept
  }

  private fun ComposeUiTest.onTheEndCard(): TabState {
    upNext.forward()
    assertEquals(UpNextCard.End, upNext.card)
    setContent { SankakuTheme { UpNextCardView(state = upNext, leftovers = EndLeftoverSources(seen)) } }
    waitForIdle()
    return tabs.activeTab
  }

  private fun ComposeUiTest.tap(row: String) {
    onNodeWithText(row).performClick()
    waitForIdle()
    assertNull(upNext.card)
    assertNotNull(tabs.keptPlace())
  }

  private fun goThroughKeptFromTheQueuePage() {
    start.openPage()
    tabs.goThroughKept(keptListed(tabs.tabs.value, gOnly = false) { null }, at = null) { false }
    start.closePage()
    upNext.itemShown(tabs.activeTab.id, tabs.activeTab.top)
  }

  private fun pressBack() {
    assertEquals(QueueBack.RunStart, queueBack(cardUp = upNext.card != null, lonePost = true, previous = true, keptRun = tabs.keptPlace() != null))
    if (upNext.backToRunOrigin() == RunOrigin.QueuePage) start.openPage()
  }

  @Test
  fun backFromARunReturnsToTheEndCardOrTheQueuePageItStartedFrom() = runComposeUiTest {
    keptPosts()
    val last = onTheEndCard()

    tap("2 kept posts not seen")
    pressBack()

    assertEquals(UpNextCard.End, upNext.card)
    assertSame(last, tabs.activeTab)
    assertNull(tabs.keptPlace())
    assertFalse(start.pageOpen)

    goThroughKeptFromTheQueuePage()
    pressBack()

    assertTrue(start.pageOpen)
    assertNull(upNext.card)
    assertNull(tabs.keptPlace())
  }

  @Test
  fun backFromALaterRunStartedOnTheEndCardReturnsToIt() = runComposeUiTest {
    keptPosts().forEach { it.markLater() }
    val last = onTheEndCard()

    tap("2 for later")
    pressBack()

    assertEquals(UpNextCard.End, upNext.card)
    assertSame(last, tabs.activeTab)
  }

  @Test
  fun aStartForgetsTheEndCardTheRunStartedOn() = runComposeUiTest {
    keptPosts()
    onTheEndCard()
    tap("2 kept posts not seen")

    start.left()
    time += 6.minutes
    start.returned()

    assertNull(tabs.keptPlace())
    assertNull(tabs.runEndCard())
  }
}
