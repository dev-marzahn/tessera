package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class NewTabWayBackTest {
  private val tabs = TabsController()
  private val navigator = TabsNavigator(tabs)
  private val newTab = NewTab(tabs)

  private fun fromItemThree(): Pair<TabState, TabState> {
    tabs.openSource("artist_a")
    val three = tabs.openSource("artist_b")
    tabs.openSource("artist_c")
    tabs.activate(three.id)
    assertEquals(2, tabs.tabs.value.indexOf(three))
    newTab.open()
    val opened = tabs.activeTab
    assertNotSame(three, opened)
    assertEquals(Route.Grid(emptyList()), opened.top)
    return three to opened
  }

  @Test
  fun backOnAnUnusedNewTabShowsTheTabItCameFrom() {
    val (three, opened) = fromItemThree()

    assertEquals(TabsController.BackStep.CloseToOpener, tabs.backStep())
    navigator.goBack()

    assertSame(three, tabs.activeTab)
    assertFalse(opened in tabs.tabs.value)
  }

  @Test
  fun cmdWOnAnUnusedNewTabShowsTheTabItCameFrom() {
    val (three, opened) = fromItemThree()

    tabs.close(tabs.active.value)

    assertSame(three, tabs.activeTab)
    assertFalse(opened in tabs.tabs.value)
  }

  @Test
  fun backOnAUsedNewTabShowsTheTabItCameFromAndKeepsIt() {
    val (three, opened) = fromItemThree()
    tabs.touchActive()

    assertEquals(TabsController.BackStep.Return, tabs.backStep())
    navigator.goBack()

    assertSame(three, tabs.activeTab)
    assertTrue(opened in tabs.tabs.value)
  }
}
