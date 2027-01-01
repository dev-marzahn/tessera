package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.data.AccessibilitySettings
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.ui.Tips
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("queue")
class UpNextCardTest {
  private val start = Instant.parse("2026-11-01T12:00:00Z")
  private var now = start
  private val clock = object : Clock {
    override fun now() = now
  }
  private val tabs = TabsController(clock = clock, moveRules = MoveRules.Path)
  private val undo = ClosedTabUndo(tabs)
  private val finds = BlockFinds(tabs, SortDeck(tabs, undo))
  private val upNext = noUpNext(tabs, finds = finds)

  private fun grid(vararg tags: String) = Route.Grid(tags.toList())

  private fun untouchedForWeeks() {
    walkTo("Last")
    now = start + 40.days
    assertEquals(listOf("Browse", "Oldest", "Middle", "Last"), tabs.tabs.value.map { it.title })
  }

  private fun walkTo(title: String) {
    listOf("oldest", "middle", "last").forEach { tabs.openSource(it) }
    while (tabs.activeTab.title != title) assertTrue(tabs.next())
  }

  private fun standOnASource() = tabs.activate(tabs.openSource("a").id)

  private fun ComposeUiTest.shell(bar: @Composable () -> Unit = {}) {
    setContent {
      SankakuTheme {
        val activeId by tabs.active.collectAsState()
        val tabList by tabs.tabs.collectAsState()
        val active = tabList.first { it.id == activeId }
        val queueSwipe = rememberQueueSwipeState(tabs, upNext, undo)
        LaunchedEffect(active.id) { upNext.itemShown(active.id, active.top) }
        Box(Modifier.size(400.dp).testTag("shell")) {
          QueueSwipeHost(
            active,
            tabs = tabs,
            upNext = upNext,
            undo = undo,
            state = queueSwipe,
            preload = { _, _ -> emptyMap() },
            content = {
              Box(Modifier.size(400.dp).testTag("grid").queueSwipe(enabled = true, from = active.id)) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) { Box(Modifier.height(4000.dp)) }
              }
            },
          )
          CompositionLocalProvider(LocalQueueSwipe provides queueSwipe, content = bar)
        }
      }
    }
  }

  private fun SemanticsNodeInteraction.swipeSideways(by: Float) {
    performTouchInput { swipe(center, center + Offset(by, 0f), 300) }
  }

  private fun ComposeUiTest.swipeTowardsTheEnd() {
    onNodeWithTag("grid").performTouchInput { swipe(Offset(width - 20f, centerY), Offset(20f, centerY), 300) }
    waitForIdle()
  }

  private fun ComposeUiTest.swipeOnShown(back: Boolean) {
    onNodeWithTag("shell").performTouchInput {
      if (back) {
        swipe(Offset(20f, centerY), Offset(width - 20f, centerY), 300)
      } else {
        swipe(Offset(width - 20f, centerY), Offset(20f, centerY), 300)
      }
    }
    waitForIdle()
  }

  private fun ComposeUiTest.titleActions() =
    onNode(isHeading()).fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty().map { it.label }

  private fun ComposeUiTest.paneTitle() =
    onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle))
      .fetchSemanticsNode()
      .config[SemanticsProperties.PaneTitle]

  @Test
  @Tag("heavy")
  fun aSwipePastTheLastItemShowsTheEndOfTheQueueNeverAnUpNextOffer() = runComposeUiTest {
    untouchedForWeeks()
    shell()

    swipeTowardsTheEnd()

    assertEquals(UpNextCard.End, upNext.card)
    onNodeWithTag(END_CARD).assertExists()
    onNodeWithText("You've reached the end").assertExists()
    onNodeWithText("Back to the start").assertExists()
    onNodeWithText("Browse").assertExists()
    onNodeWithText("Pick up", substring = true).assertDoesNotExist()
    onNodeWithText("Last chance", substring = true).assertDoesNotExist()
    onNodeWithTag("grid").assertDoesNotExist()
    assertEquals("Last", tabs.activeTab.title)
  }

  @Test
  fun theSearchLineShowsNoSearchOnTheCardNeverTheGridsBehind() {
    standOnASource()
    val top = tabs.activeTab.top
    assertEquals(top, shownSearch(null, top))

    upNext.forward()
    assertEquals(UpNextCard.End, upNext.card)
    assertEquals(grid(), shownSearch(upNext.endCard, top))
  }

  @Test
  @Tag("heavy")
  fun backToTheStartGoesToItemOne() = runComposeUiTest {
    standOnASource()
    shell()
    swipeTowardsTheEnd()

    onNodeWithContentDescription("Back to the start of the queue").performClick()
    waitForIdle()

    assertNull(upNext.card)
    assertEquals(tabs.tabs.value.first().id, tabs.activeTab.id)
    onNodeWithTag("grid").assertExists()
  }

  @Test
  @Tag("heavy")
  fun theEndOfTheQueueTitleIsAHeadingTheFocusMovesToAndTheActionsAreButtonsAndCustomActions() = runComposeUiTest {
    standOnASource()
    shell()
    swipeTowardsTheEnd()

    onNode(isHeading()).assertIsFocused()
    assertEquals(END_PANE, paneTitle())
    assertEquals(listOf("Back to the start", "Browse", "Back to A"), titleActions())
    onNodeWithContentDescription("Browse, a new grid").assert(hasClickAction())

    val browse = onNode(isHeading()).fetchSemanticsNode().config[SemanticsActions.CustomActions]
      .single { it.label == "Browse" }
    runOnIdle { browse.action() }
    waitForIdle()
    assertNull(upNext.card)
    assertEquals(grid(), tabs.activeTab.top)
  }

  @Test
  @Tag("heavy")
  fun aSwipeBackOnTheEndOfTheQueueShowsTheLastItem() = runComposeUiTest {
    standOnASource()
    shell()
    swipeTowardsTheEnd()
    assertEquals(UpNextCard.End, upNext.card)

    swipeOnShown(back = true)

    assertNull(upNext.card)
    onNodeWithTag("grid").assertExists()
    assertEquals("A", tabs.activeTab.title)
  }

  @Test
  @Tag("heavy")
  fun aSwipeForwardOnTheCardDoesNothing() = runComposeUiTest {
    untouchedForWeeks()
    shell()
    swipeTowardsTheEnd()
    assertEquals(UpNextCard.End, upNext.card)

    swipeOnShown(back = false)

    assertEquals(UpNextCard.End, upNext.card)
    assertEquals("Last", tabs.activeTab.title)
  }

  @Test
  @Tag("heavy")
  fun theSwipeBackIsACustomActionOnTheCardsTitle() = runComposeUiTest {
    standOnASource()
    shell()
    swipeTowardsTheEnd()

    val back = onNode(isHeading()).fetchSemanticsNode().config[SemanticsActions.CustomActions]
      .single { it.label == "Back to A" }
    runOnIdle { back.action() }
    waitForIdle()

    assertNull(upNext.card)
    assertEquals("A", tabs.activeTab.title)
  }

  @Composable
  private fun Bar(buttons: Boolean) {
    QueueBar(
      onOpenQueue = {},
      controller = tabs,
      undo = undo,
      settings = remember { AccessibilitySettings(InMemoryTextFile()).apply { setShowQueueButtons(buttons) } },
      tips = remember { Tips(InMemoryTextFile(), touch = false) },
      upNext = upNext,
    )
  }

  private fun ComposeUiTest.pill(buttons: Boolean) {
    setContent {
      SankakuTheme {
        Box(Modifier.size(412.dp, 300.dp)) { Bar(buttons) }
      }
    }
  }

  private fun ComposeUiTest.undoAndPillAfterADrop(): List<SemanticsNodeInteraction> {
    val dropped = tabs.tabs.value.first { it.title == "Oldest" }.id
    runOnIdle { undo.close(dropped) }
    return listOf(onNodeWithContentDescription(UNDO_CLOSE_LABEL), onNodeWithTag(COUNT_PILL))
  }

  @Test
  @Tag("heavy")
  fun aSwipeFromUndoOrThePillOverAGridOrTheEndCardMovesTheQueue() = runComposeUiTest {
    untouchedForWeeks()
    shell { Bar(buttons = false) }

    for (start in undoAndPillAfterADrop()) {
      start.swipeSideways(by = 180f)
      runOnIdle { assertEquals("Middle", tabs.activeTab.title) }
      start.swipeSideways(by = -180f)
      runOnIdle { assertEquals("Last", tabs.activeTab.title) }

      start.swipeSideways(by = -180f)
      runOnIdle { assertEquals(UpNextCard.End, upNext.card) }
      start.swipeSideways(by = 180f)
      runOnIdle {
        assertNull(upNext.card)
        assertEquals("Last", tabs.activeTab.title)
      }
    }
  }

  @Test
  @Tag("heavy")
  fun aSwipeOnOverTheFoundCardShowsTheItemBehindIt() = runComposeUiTest {
    leavingMiddleWithAFind()
    shell()
    onNodeWithTag(BLOCK_FINDS_CARD).assertExists()

    swipeOnShown(back = false)

    onNodeWithTag(BLOCK_FINDS_CARD).assertDoesNotExist()
    onNodeWithTag("grid").assertExists()
    assertEquals("Scenery", tabs.activeTab.title)
  }

  @Test
  @Tag("heavy")
  fun aSwipeBackOverTheFoundCardShowsTheItemJustLeft() = runComposeUiTest {
    leavingMiddleWithAFind()
    shell()

    swipeOnShown(back = true)

    onNodeWithTag(BLOCK_FINDS_CARD).assertDoesNotExist()
    assertEquals("kept", tabs.activeTab.title)
  }

  @Test
  @Tag("heavy")
  fun aSwipeFromThePillMovesTheFoundCardToo() = runComposeUiTest {
    leavingMiddleWithAFind()
    shell { Bar(buttons = false) }

    onNodeWithTag(COUNT_PILL).swipeSideways(by = 180f)

    onNodeWithTag(BLOCK_FINDS_CARD).assertDoesNotExist()
    runOnIdle { assertEquals("kept", tabs.activeTab.title) }
  }

  private fun leavingMiddleWithAFind() {
    walkTo("Middle")
    tabs.keep("kept")
    TabsNavigator(tabs).openInNewTab(grid("scenery"))
    repeat(2) { assertTrue(tabs.next()) }
    assertEquals(listOf("Scenery", "Middle"), listOf(finds.next?.title, finds.offer?.name))
  }

  @Test
  @Tag("heavy")
  fun theCountPillsArrowsGoToTheEndAndBack() = runComposeUiTest {
    untouchedForWeeks()
    pill(buttons = true)

    onNodeWithContentDescription(END_PANE).performClick()
    waitForIdle()
    assertEquals(UpNextCard.End, upNext.card)
    onNodeWithContentDescription(NEXT_ITEM, substring = true).assertIsNotEnabled()

    onNodeWithContentDescription("Back to Last").performClick()
    waitForIdle()
    assertNull(upNext.card)
    assertEquals("Last", tabs.activeTab.title)
  }

  @Test
  @Tag("heavy")
  fun theCountPillOffersTheEndToTalkBack() = runComposeUiTest {
    untouchedForWeeks()
    pill(buttons = false)
    fun actions() = onNodeWithContentDescription("Queue, ", substring = true)
      .fetchSemanticsNode().config[SemanticsActions.CustomActions]

    runOnIdle { actions().single { it.label == END_PANE }.action() }
    waitForIdle()
    assertEquals(UpNextCard.End, upNext.card)
    assertTrue(actions().none { it.label == NEXT_ITEM || it.label == END_PANE })
  }
}
