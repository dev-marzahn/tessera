package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class BackArrowTest {
  private val tabs = TabsController()
  private val navigator = TabsNavigator(tabs)

  private data class Shown(val active: TabId, val queue: List<TabId>, val depth: Int)

  private fun shown() = Shown(tabs.activeTab.id, tabs.tabs.value.map { it.id }, tabs.activeTab.backStack.size)

  private fun assertBackActs() {
    assertNotNull(tabs.backStep())
    val before = shown()
    navigator.goBack()
    assertNotEquals(before, shown())
  }

  private fun assertChosenStepLeavesTheTab() {
    val tab = tabs.activeTab
    val leftTheTab = when (tabs.backStep()) {
      TabsController.BackStep.Return -> tabs.backReturn(tab.id)
      TabsController.BackStep.CloseToOpener -> tabs.closeBackSaying(tab.id, messages = null)
      TabsController.BackStep.ToPrevious -> tabs.backToPrevious()
      TabsController.BackStep.InItem, null -> false
    }
    assertTrue(leftTheTab)
    assertNotSame(tab, tabs.activeTab)
  }

  @Test
  fun everyStepBackChoosesBesideTheItemsOwnLeavesTheTab() {
    val (k3, _, _) = keptRun()
    navigator.goTo(Route.Grid(listOf("tag_t")))
    assertChosenStepLeavesTheTab()
    assertSame(k3, tabs.activeTab)

    navigator.goTo(Route.Grid(listOf("tag_u")))
    tabs.activeTab.markTouched(tabs.activeTab.top as Route.Grid)
    assertChosenStepLeavesTheTab()
    assertSame(k3, tabs.activeTab)

    val a = tabs.openSource("artist_a2")
    val k1 = tabs.keepInto(a, "k9")
    tabs.activate(k1.id)
    assertEquals(TabsController.BackStep.ToPrevious, tabs.backStep())
    assertChosenStepLeavesTheTab()
  }

  private fun assertBackIdle() {
    assertNull(tabs.backStep())
    val before = shown()
    navigator.goBack()
    assertEquals(before, shown())
  }

  private fun keptRun(): List<TabState> {
    val a = tabs.openSource("artist_a")
    val b = tabs.openSource("artist_b")
    val order = listOf(tabs.keepInto(b, "k3"), tabs.keepInto(a, "k1"), tabs.keepInto(a, "k2"))
    tabs.startKeptRun(order.map { it.id }, order.first().id)
    return order
  }

  @Test
  fun aFindOpenedFromAKeptPostShowsTheArrowAndBackReturnsToThePost() {
    val (k3, _, _) = keptRun()
    navigator.goTo(Route.Grid(listOf("tag_t")))

    assertEquals(TabsController.BackStep.CloseToOpener, tabs.backStep())
    assertBackActs()
    assertSame(k3, tabs.activeTab)
  }

  @Test
  fun aFindUsedAfterOpeningStillShowsTheArrow() {
    val (k3, _, _) = keptRun()
    navigator.goTo(Route.Grid(listOf("tag_t")))
    tabs.activeTab.markTouched(tabs.activeTab.top as Route.Grid)

    assertEquals(TabsController.BackStep.Return, tabs.backStep())
    assertBackActs()
    assertSame(k3, tabs.activeTab)
  }

  @Test
  fun aRowJumpShowsTheArrowAndBackGoesWhereItCameFrom() {
    val a = tabs.openSource("artist_a", shown = true)
    val x = tabs.openSource("artist_x")
    tabs.jumpTo(x.id)

    assertEquals(TabsController.BackStep.Return, tabs.backStep())
    assertBackActs()
    assertSame(a, tabs.activeTab)
  }

  @Test
  fun aLonePostWithAnItemBeforeItShowsTheArrow() {
    val a = tabs.openSource("artist_a")
    val k1 = tabs.keepInto(a, "k1")
    tabs.activate(k1.id)

    assertEquals(TabsController.BackStep.ToPrevious, tabs.backStep())
    assertBackActs()
    assertSame(a, tabs.activeTab)
  }

  @Test
  fun theFirstPostOfAKeptRunHidesTheArrowThoughItIsntFirstInTheQueue() {
    val (k3, _, _) = keptRun()
    assertNotEquals(0, tabs.tabs.value.indexOf(k3))

    assertBackIdle()
  }

  @Test
  fun anItemWithNoWayBackHidesTheArrow() {
    assertBackIdle()
  }
}
