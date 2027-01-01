package dev.marzahn.sankaku.tabs

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.marzahn.sankaku.EndCardOr
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.WindowBackInput
import dev.marzahn.sankaku.data.GridPlace
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.shell.BackOverrides
import dev.marzahn.sankaku.ui.Tip
import dev.marzahn.sankaku.ui.Tips
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("queue")
class DesktopMoveOnTest {
  private val tabs = TabsController(RecordingTabStateStore())
  private val upNext = noUpNext(tabs)
  private val overrides = BackOverrides()

  private fun queueEndingOnAKeptPost(): TabState {
    val source = tabs.openSource("first", shown = true)
    tabs.keepInto(source, "1")
    val last = tabs.keepInto(source, "2")
    tabs.activate(last.id)
    assertEquals(last.id, tabs.tabs.value.last().id)
    return last
  }

  private fun ComposeUiTest.showDesktop(leftovers: EndLeftoverSources? = null, window: @Composable () -> Unit = {}) {
    setContent {
      SankakuTheme {
        window()
        EndCardOr(upNext, openQueueList = {}, overrides = overrides, leftovers = leftovers) { Text("the tab") }
      }
    }
    waitForIdle()
  }

  @Test
  fun movingOnFromTheLastItemShowsTheEndCardAndMarksItMovedOnFrom() {
    val last = queueEndingOnAKeptPost()
    assertFalse(last.later)

    upNext.cycle(forward = true)

    assertEquals(UpNextCard.End, upNext.card)
    assertEquals(last.id, tabs.activeTab.id)
    assertTrue(last.later)
  }

  @Test
  fun movingOnFromTheEndCardWrapsToItemOne() {
    queueEndingOnAKeptPost()
    upNext.cycle(forward = true)

    upNext.cycle(forward = true)

    assertNull(upNext.card)
    assertEquals(tabs.tabs.value.first().id, tabs.activeTab.id)
  }

  @Test
  fun movingBackFromTheEndCardShowsTheLastItem() {
    val last = queueEndingOnAKeptPost()
    upNext.cycle(forward = true)

    upNext.cycle(forward = false)

    assertNull(upNext.card)
    assertEquals(last.id, tabs.activeTab.id)
  }

  @Test
  fun theEndCardIsNeitherSavedNorCounted() {
    queueEndingOnAKeptPost()
    tabs.movedOn()
    val savedBefore = tabs.saved()
    val itemsBefore = tabs.tabs.value.map { it.id }
    val countedBefore = countedItems(tabs.tabs.value)

    upNext.cycle(forward = true)

    assertEquals(UpNextCard.End, upNext.card)
    assertEquals(savedBefore, tabs.saved())
    assertEquals(itemsBefore, tabs.tabs.value.map { it.id })
    assertEquals(countedBefore, countedItems(tabs.tabs.value))
  }

  @Test
  fun movesBeforeTheLastItemStepAsBefore() {
    val source = tabs.openSource("first", shown = true)
    tabs.keepInto(source, "1")
    tabs.activate(source.id)

    upNext.cycle(forward = true)

    assertNull(upNext.card)
    assertEquals("1", (tabs.activeTab.top as? Route.Post)?.id)
  }

  @Test
  fun movingOnFromAKeptPostLeavesTheLaterHintAlone() {
    val tips = Tips(InMemoryTextFile(), touch = true)
    val upNext = noUpNext(tabs, tips = tips)
    val source = tabs.openSource("first", shown = true)
    val kept = tabs.keepInto(source, "1")
    tabs.keepInto(source, "2")
    tabs.activate(kept.id)

    upNext.cycle(forward = true)

    assertTrue(tips.pending(Tip.LaterHint))
  }

  @Test
  fun movingBackFromItemOneStillWrapsToTheLastItem() {
    val last = queueEndingOnAKeptPost()
    tabs.activate(tabs.tabs.value.first().id)

    upNext.cycle(forward = false)

    assertNull(upNext.card)
    assertEquals(last.id, tabs.activeTab.id)
  }

  @Test
  fun aKeptRunEndsOnItsEndCardThenWrapsToItemOne() {
    val source = tabs.openSource("first", shown = true)
    val one = tabs.keepInto(source, "1")
    val two = tabs.keepInto(source, "2")
    tabs.open(Route.Grid(listOf("after")), background = true)
    tabs.startKeptRun(listOf(one.id, two.id), at = two.id)

    upNext.cycle(forward = true)
    assertEquals(UpNextCard.KeptEnd, upNext.card)

    upNext.cycle(forward = true)
    assertNull(upNext.card)
    assertEquals(tabs.tabs.value.first().id, tabs.activeTab.id)
    assertNull(tabs.keptPlace())
  }

  @Test
  fun closingOnTheEndCardLeavesTheCardAndKeepsTheLastItem() {
    val last = queueEndingOnAKeptPost()
    upNext.cycle(forward = true)
    val itemsBefore = tabs.tabs.value.map { it.id }

    upNext.closeActive()

    assertNull(upNext.card)
    assertEquals(itemsBefore, tabs.tabs.value.map { it.id })
    assertEquals(last.id, tabs.activeTab.id)
  }

  @Test
  @Tag("heavy")
  fun desktopShowsTheEndCardInPlaceOfTheTabAndBackLeavesIt() = runComposeUiTest {
    queueEndingOnAKeptPost()
    showDesktop()
    onNodeWithText("the tab").assertExists()

    upNext.cycle(forward = true)
    waitForIdle()
    onNodeWithText("You've reached the end").assertExists()
    onNodeWithText("the tab").assertDoesNotExist()

    runOnIdle { assertTrue(overrides.back()) }
    waitForIdle()
    onNodeWithText("the tab").assertExists()
    assertNull(upNext.card)
  }

  @Test
  @Tag("heavy")
  fun theWindowsBackLeavesTheEndCardWithoutGoingBackInTheQueue() = runComposeUiTest {
    val last = queueEndingOnAKeptPost()
    val window = WindowBackInput()
    val navigator = TabsNavigator(tabs)
    showDesktop { window.Window(goBack = navigator::goBack, overrides = overrides) }
    upNext.cycle(forward = true)
    waitForIdle()

    runOnIdle { window.back() }
    waitForIdle()

    onNodeWithText("the tab").assertExists()
    assertNull(upNext.card)
    assertEquals(last.id, tabs.activeTab.id)
    assertEquals(2, tabs.tabs.value.count { it.top is Route.Post })
  }

  @Test
  @Tag("heavy")
  fun theDesktopEndCardOffersNoSortRow() = runComposeUiTest {
    val seen = SeenStore(InMemoryTextFile())
    tabs.openSource("new_one")
    tabs.openSource("new_two")
    val last = tabs.openSource("last", shown = true)
    last.reportPlace(last.top as Route.Grid, GridPlace("p1", "c1", 0, index = 0))
    tabs.activate(last.id)
    assertEquals(2, newSources(tabs.tabs.value).size)

    showDesktop(leftovers = EndLeftoverSources(seen))
    upNext.cycle(forward = true)
    waitForIdle()

    onNodeWithText("You've reached the end").assertExists()
    onNodeWithText("Sort 2 new").assertDoesNotExist()
  }
}
