package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.ScrollWheel
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.ui.Messages
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import kotlinx.coroutines.flow.flowOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Tag

private const val TABS = 1_300

private const val MOST_COMPOSED = 20

private const val ROUNDING = 0.1f

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("queue")
class TabStripManyTabsTest {
  private val tabs = TabsController()
  private val seen = SeenStore(InMemoryTextFile())
  private var width by mutableIntStateOf(1_280)

  private val isTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

  init {
    (1 until TABS).forEach { tabs.open(Route.Grid(listOf("tag_$it")), background = true) }
    tabs.activate(tabs.tabs.value.first().id)
  }

  private fun manyTabsTest(block: suspend ComposeUiTest.() -> Unit) =
    runDesktopComposeUiTest(width = 1_280, height = 300) { block() }

  private fun ComposeUiTest.strip() = setContent {
    SankakuTheme {
      Box(Modifier.width(width.dp)) {
        TabStrip(
          controller = tabs,
          clearViewed = ClearViewed(
            tabs,
            seen,
            ClearedUndoOnTopLine(ClosedTabUndo(tabs), Messages()),
          ),
          tabPosts = { ids -> flowOf(ids.associateWith { TabPost(favourited = true, lowercaseTags = emptyList()) }) },
          seen = seen,
          onShowAll = {},
        )
      }
    }
  }

  private fun title(index: Int) = tabs.tabs.value[index].title

  private fun ComposeUiTest.tab(title: String) = onNode(hasContentDescription(title) and isTab)

  private fun ComposeUiTest.composed(): List<SemanticsNode> = onAllNodes(isTab).fetchSemanticsNodes()

  private fun SemanticsNode.title() = config[SemanticsProperties.ContentDescription].single()

  private fun ComposeUiTest.viewport() = onNodeWithTag(TABS_VIEWPORT_TAG).fetchSemanticsNode().boundsInRoot

  private fun ComposeUiTest.placesInView(): Map<String, Float> {
    val viewport = viewport()
    return composed()
      .filter { it.positionInRoot.x < viewport.right && it.positionInRoot.x + it.size.width > viewport.left }
      .associate { it.title() to it.positionInRoot.x }
  }

  private fun ComposeUiTest.hiddenCount(side: String): Int =
    onAllNodesWithContentDescription(side, substring = true).fetchSemanticsNodes().singleOrNull()
      ?.config?.getOrNull(SemanticsProperties.ContentDescription)?.single()?.substringBefore(' ')?.toInt() ?: 0

  private fun ComposeUiTest.assertActiveWholeAndEveryTabCounted() {
    waitForIdle()
    val viewport = viewport()
    val active = tab(tabs.activeTab.title).fetchSemanticsNode()
    val left = active.positionInRoot.x
    assertTrue(
      left >= viewport.left && left + active.size.width <= viewport.right,
      "the active tab at $left, ${active.size.width} wide, is cut by $viewport",
    )
    val composed = composed()
    assertTrue(composed.size <= MOST_COMPOSED, "${composed.size} tabs are composed")
    val shown = composed.count {
      val start = it.positionInRoot.x
      val inView = minOf(start + it.size.width, viewport.right) - maxOf(start, viewport.left)
      inView * 2 >= it.size.width
    }
    assertEquals(
      tabs.tabs.value.size,
      hiddenCount("before") + shown + hiddenCount("after"),
      "${hiddenCount("before")} before, $shown shown, ${hiddenCount("after")} after",
    )
  }

  private fun ComposeUiTest.wheel(delta: Float, wheel: ScrollWheel = ScrollWheel.Vertical) {
    onNodeWithTag(TABS_VIEWPORT_TAG).performMouseInput {
      moveTo(center)
      scroll(delta, wheel)
    }
    waitForIdle()
  }

  @Test
  fun theSidewaysWheelScrollsTheStripBothWays() = manyTabsTest {
    strip()
    waitForIdle()
    val atTheStart = placesInView()

    wheel(500f, ScrollWheel.Horizontal)
    assertFalse(title(0) in placesInView())
    wheel(-500f, ScrollWheel.Horizontal)
    assertEquals(atTheStart, placesInView())
  }

  @Test
  fun aTabScrolledIntoViewShowsItsTwinNumberItsHeartAndThatItWasSeen() = manyTabsTest {
    tabs.activate(tabs.tabs.value.last().id)
    listOf("p1", "p2").forEach { id ->
      tabs.openInBlock(listOf(Route.Post(id, null, listOf("xingtong"), label = "Xingtong", rating = "s")))
      seen.record(id, null)
    }
    tabs.activate(tabs.tabs.value.first().id)
    strip()
    waitForIdle()
    tab("Xingtong · 2").assertDoesNotExist()

    wheel(100_000f)

    assertTrue("Xingtong · 2" in placesInView())
    val states = tab("Xingtong · 2").fetchSemanticsNode().config[SemanticsProperties.StateDescription]
    assertEquals("Seen, $FAVOURITED_TAB", states)
  }

  @Test
  fun aJumpOfAnyLengthShowsTheActiveTabWholeAndComposesFewTabs() = manyTabsTest {
    strip()
    assertActiveWholeAndEveryTabCounted()
    val atTheStart = viewport()

    listOf(TABS / 2, TABS - 1, 200, 0, 1_000).forEach { index ->
      tabs.activate(tabs.tabs.value[index].id)
      assertActiveWholeAndEveryTabCounted()
      assertEquals(atTheStart, viewport(), "the strip was resized")
    }
  }

  @Test
  fun closingTheLastTabReopeningItAndNarrowingKeepTheActiveTabWhole() = manyTabsTest {
    tabs.activate(tabs.tabs.value.last().id)
    strip()
    assertActiveWholeAndEveryTabCounted()

    tabs.close(tabs.active.value)
    assertActiveWholeAndEveryTabCounted()

    tabs.activate(tabs.tabs.value.first().id)
    waitForIdle()
    tabs.reopenClosed()
    assertEquals(TABS - 1, tabs.tabs.value.indexOf(tabs.activeTab))
    assertActiveWholeAndEveryTabCounted()

    tabs.activate(tabs.tabs.value[TABS / 2].id)
    listOf(900, 600, 400, 1_280).forEach {
      width = it
      assertActiveWholeAndEveryTabCounted()
    }
  }

  @Test
  fun tabIntoTheStripLandsOnTheActiveTabScrolledFarAway() = manyTabsTest {
    tabs.activate(tabs.tabs.value[1_000].id)
    strip()
    waitForIdle()
    wheel(-10_000f)
    assertTrue(title(1_000) !in placesInView())

    onNodeWithContentDescription("before", substring = true)
      .requestFocus()
      .performKeyInput { pressKey(Key.Tab) }
    waitForIdle()

    tab(title(1_000)).assertIsFocused()
    assertTrue(title(1_000) in placesInView())
  }

  @Test
  fun tabGoesOnToTheNextTabPastTheViewAndAfterScrollingAway() = manyTabsTest {
    strip()
    tab(title(0)).requestFocus()
    (1..12).forEach { next ->
      onRoot().performKeyInput { pressKey(Key.Tab) }
      waitForIdle()
      tab(title(next)).assertIsFocused()
      assertTrue(title(next) in placesInView(), "${title(next)} has the focus out of view")
    }

    wheel(5_000f)
    assertTrue(title(12) !in placesInView())
    onRoot().performKeyInput { pressKey(Key.Tab) }
    waitForIdle()

    tab(title(13)).assertIsFocused()
    assertTrue(title(13) in placesInView())
  }

  @Test
  fun closingAndReopeningTabsAwayFromTheViewMovesNothingInIt() = manyTabsTest {
    strip()
    wheel(5_000f)
    val before = placesInView()
    assertFalse(title(0) in before)

    val closed = listOf(3, TABS - 10).map { requireNotNull(tabs.close(tabs.tabs.value[it].id)) }
    waitForIdle()
    assertEquals(before, placesInView())

    closed.asReversed().forEach { tabs.reopen(it, Closing.OnQueuePage) }
    waitForIdle()
    assertEquals(TABS, tabs.tabs.value.size)
    assertEquals(before, placesInView())
  }

  @Test
  fun aTabCountWithOneDigitLessOrMoreMovesNothingInViewWithTheActiveTabFarAway() = manyTabsTest {
    repeat(TABS - 1_000) { tabs.close(tabs.tabs.value.last().id) }
    strip()
    wheel(5_000f)
    val before = placesInView()
    assertFalse(tabs.activeTab.title in before)
    val inner = before - setOf(before.keys.first(), before.keys.last())

    val closed = requireNotNull(tabs.close(tabs.tabs.value.last().id))
    waitForIdle()
    assertEquals(999, tabs.tabs.value.size)
    assertEquals(inner, placesInView().filterKeys { it in inner })

    tabs.reopen(closed, Closing.OnQueuePage)
    waitForIdle()
    assertEquals(1_000, tabs.tabs.value.size)
    assertEquals(inner, placesInView().filterKeys { it in inner })
  }

  @Test
  fun theWheelStopsAJumpToTheActiveTab() = scrollingStopsAJump { wheel(-50f) }

  @Test
  fun draggingStopsAJumpToTheActiveTab() = scrollingStopsAJump {
    onNodeWithTag(TABS_VIEWPORT_TAG).performMouseInput {
      moveTo(center)
      press()
      repeat(10) { moveBy(Offset(30f, 0f)) }
      release()
    }
  }

  private fun scrollingStopsAJump(scroll: ComposeUiTest.() -> Unit) = manyTabsTest {
    strip()
    waitForIdle()
    mainClock.autoAdvance = false
    tabs.activate(tabs.tabs.value[TABS / 2].id)
    mainClock.advanceTimeBy(100)
    val midJump = placesInView()
    assertFalse(tabs.activeTab.title in midJump, "the jump was over before the scroll")

    scroll()
    mainClock.advanceTimeByFrame()
    val scrolled = placesInView()
    assertNotEquals(midJump, scrolled)

    onNodeWithTag(TABS_VIEWPORT_TAG).performMouseInput { exit() }
    mainClock.advanceTimeBy(2_000)
    assertEquals(scrolled, placesInView())
  }

  @Test
  fun aReopenedTabPulsesOnceAndNotAgainWhenItIsScrolledBack() = manyTabsTest {
    val far = tabs.tabs.value[900]
    val farTitle = far.title
    tabs.close(far.id)
    strip()
    waitForIdle()
    val swollen = requireNotNull(crossWidth(title(0))) + ROUNDING

    mainClock.autoAdvance = false
    tabs.reopenClosed()
    assertTrue(widestCrossInTwoSeconds(farTitle) > swollen, "the reopened tab didn't pulse")

    tabs.activate(tabs.tabs.value.first().id)
    mainClock.advanceTimeBy(2_000)
    assertTrue(composed().none { it.title() == farTitle })
    tabs.activate(tabs.tabs.value[901].id)
    assertTrue(widestCrossInTwoSeconds(farTitle) <= swollen, "the tab pulsed again")
  }

  private fun ComposeUiTest.widestCrossInTwoSeconds(title: String): Float =
    (1..125).mapNotNull {
      mainClock.advanceTimeByFrame()
      crossWidth(title)
    }.max()

  private fun ComposeUiTest.crossWidth(title: String): Float? {
    val cross = hasContentDescription(CLOSE_TAB) and hasAnyAncestor(hasContentDescription(title))
    return onAllNodes(cross, useUnmergedTree = true).fetchSemanticsNodes().singleOrNull()?.boundsInRoot?.width
  }

  @Test
  fun aTabScrolledIntoViewClosesByMiddleClickAndByItsCross() = manyTabsTest {
    strip()
    wheel(5_000f)
    val (first, second) = placesInView().keys.drop(1)

    tab(first).performMouseInput { click(center, MouseButton.Tertiary) }
    waitForIdle()
    assertTrue(tabs.tabs.value.none { it.title == first })

    tab(second).performMouseInput { click(Offset(width - 16f, height / 2f)) }
    waitForIdle()
    assertTrue(tabs.tabs.value.none { it.title == second })
    assertEquals(TABS - 2, tabs.tabs.value.size)
  }

  @Test
  fun aSlowPressOnATabFarFromTheActiveOneLeavesTheStripWhereItIs() = manyTabsTest {
    strip()
    wheel(5_000f)
    val before = placesInView()
    val pressed = before.keys.drop(1).first()

    tab(pressed).performMouseInput {
      moveTo(center)
      press()
    }
    mainClock.advanceTimeBy(300)
    assertEquals(before, placesInView())

    tab(pressed).performMouseInput { release() }
    waitForIdle()
    assertEquals(pressed, tabs.activeTab.title)
  }

  @Test
  fun draggingScrollsTheStripOnFromWhereItIs() = manyTabsTest {
    strip()
    wheel(5_000f)
    val before = placesInView()

    onNodeWithTag(TABS_VIEWPORT_TAG).performMouseInput {
      moveTo(center)
      press()
      repeat(10) { moveBy(Offset(-30f, 0f)) }
      release()
    }
    waitForIdle()

    val distances = placesInView().filterKeys { it in before }.map { (title, x) -> before.getValue(title) - x }
    assertTrue(distances.isNotEmpty() && distances.all { it in 1f..300f }, "the tabs moved by $distances")
  }
}
