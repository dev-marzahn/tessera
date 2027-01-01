package dev.marzahn.sankaku.tabs

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.data.StartOn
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
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("queue")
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
    val kept = queueListing(tabs.tabs.value, emptyList(), inline = null, query = null, gOnly = false).keptPosts
    tabs.startKeptRun(kept.map { it.id }, kept.first().id)
    start.closePage()
    upNext.itemShown(tabs.activeTab.id, tabs.activeTab.top)
  }

  private fun startAgain() {
    start.left()
    time += 6.minutes
    start.returned()
  }

  private fun pressBack() {
    assertEquals(
      QueueBack.RunStart,
      queueBack(cardUp = upNext.card != null, lonePost = true, previous = true, keptRun = tabs.keptPlace() != null),
    )
    upNext.backToRunOrigin().land(start::openPage)
  }

  private fun pressSortBack() =
    sortDeckBack(deck, upNext::endSort, onGoIn = start::closePage, onToQueue = start::openPage)

  private fun newSourcesForSort(): TabState {
    tabs.open(Route.Grid(listOf("artist_a")), background = true)
    tabs.open(Route.Grid(listOf("artist_b")), background = true)
    val lastRoute = Route.Grid(listOf("last"))
    return tabs.openSource("last", shown = true).also {
      it.markTouched(lastRoute)
      tabs.activate(it.id)
    }
  }

  @Test
  @Tag("heavy")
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
  @Tag("heavy")
  fun backFromALaterRunStartedOnTheEndCardReturnsToIt() = runComposeUiTest {
    keptPosts().forEach { it.markLater() }
    val last = onTheEndCard()

    tap("2 for later")
    pressBack()

    assertEquals(UpNextCard.End, upNext.card)
    assertSame(last, tabs.activeTab)
  }

  @Test
  @Tag("heavy")
  fun aStartOnBrowseEndsTheRunAndForgetsTheEndCardItStartedOn() = runComposeUiTest {
    privacy.setStartOn(StartOn.Browse)
    keptPosts()
    onTheEndCard()
    tap("2 kept posts not seen")

    startAgain()

    assertNull(tabs.keptPlace())
    assertNull(tabs.runEndCard())
  }

  @Test
  @Tag("heavy")
  fun aStartOnTheQueueKeepsTheRunAndTheEndCardItStartedOn() = runComposeUiTest {
    privacy.setStartOn(StartOn.Queue)
    keptPosts()
    val last = onTheEndCard()
    tap("2 kept posts not seen")
    val place = tabs.keptPlace()

    startAgain()

    assertEquals(place, tabs.keptPlace())
    assertEquals(last.id, tabs.runEndCard())
  }

  @Test
  @Tag("heavy")
  fun backOnTheSortDeckStartedFromTheEndCardShowsTheTallyThenReturnsToTheEndCard() = runComposeUiTest {
    newSourcesForSort()
    val last = onTheEndCard()

    onNodeWithText("Sort 2 new").performClick()
    waitForIdle()
    assertNull(upNext.card)
    assertTrue(deck.running)
    assertFalse(deck.stopped)

    pressSortBack()
    assertTrue(deck.running)
    assertTrue(deck.stopped)
    assertNull(upNext.card)

    pressSortBack()
    assertEquals(UpNextCard.End, upNext.card)
    assertSame(last, tabs.activeTab)
    assertFalse(deck.running)
    assertFalse(start.pageOpen)
  }

  @Test
  fun backOnTheSortDeckStartedFromTheQueuePageEndsOnTheQueuePage() {
    newSourcesForSort()
    start.openPage()
    deck.start()

    pressSortBack()
    assertTrue(deck.stopped)

    pressSortBack()
    assertTrue(start.pageOpen)
    assertNull(upNext.card)
    assertFalse(deck.running)
  }

  @Test
  @Tag("heavy")
  fun aNewSortRunFromTheQueuePageOrAStartForgetsTheEndCardOrigin() = runComposeUiTest {
    newSourcesForSort()
    onTheEndCard()
    onNodeWithText("Sort 2 new").performClick()
    waitForIdle()
    assertNotNull(deck.runEndCard())

    start.openPage()
    deck.start()
    assertNull(deck.runEndCard())
    pressSortBack()
    pressSortBack()
    assertTrue(start.pageOpen)
    assertNull(upNext.card)

    start.closePage()
    upNext.forward()
    upNext.sort()
    assertNotNull(deck.runEndCard())

    start.left()
    time += 6.minutes
    start.returned()

    assertFalse(deck.running)
    assertNull(deck.runEndCard())
    assertNull(upNext.card)
  }

  @Test
  @Tag("heavy")
  fun backOnTheSortTallyFallsBackToTheQueuePageWhenTheEndCardItemClosed() = runComposeUiTest {
    val last = newSourcesForSort()
    onTheEndCard()
    onNodeWithText("Sort 2 new").performClick()
    waitForIdle()
    tabs.close(last.id)

    pressSortBack()
    pressSortBack()

    assertTrue(start.pageOpen)
    assertNull(upNext.card)
    assertFalse(deck.running)
  }
}
