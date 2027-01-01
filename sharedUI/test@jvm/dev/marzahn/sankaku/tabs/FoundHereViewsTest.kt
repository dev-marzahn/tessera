package dev.marzahn.sankaku.tabs

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.features.grid.ViewerPosts
import dev.marzahn.sankaku.features.grid.phoneViewerTest
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("queue")
class FoundHereViewsTest {
  private val tabs = TabsController()
  private val navigator = TabsNavigator(tabs)
  private val deck = SortDeck(tabs, ClosedTabUndo(tabs))
  private val finds = BlockFinds(tabs, deck)
  private val upNext = noUpNext(tabs, deck = deck, finds = finds)
  private val artistX = Route.Grid(listOf("artist_x"))
  private val landscape = Route.Grid(listOf("landscape"))

  private val x: TabState = run {
    tabs.open(landscape, background = true)
    navigator.goTo(artistX)
    tabs.activeTab.markTouched(artistX)
    navigator.openInNewTab(Route.Grid(listOf("scenery")))
    navigator.openInNewTab(Route.Grid(listOf("artist_y")))
    tabs.activeTab
  }

  private fun find(title: String) = tabs.tabs.value.single { it.title == title }

  @Test
  fun theChipCountsTheFindsAndItsSheetListsThem() = runComposeUiTest {
    setContent { SankakuTheme { FoundHereChip(x, artistX, visible = true, touch = true, tabs = tabs, deck = deck) } }

    onNodeWithText("$FOUND_HERE · 2").assertIsDisplayed()
    onNodeWithTag(FOUND_HERE_CHIP).performClick()

    onNodeWithTag(FOUND_HERE_SHEET).assertIsDisplayed()
    onNodeWithText("Found on Artist X").assertIsDisplayed()
    onNodeWithText("2 searches opened from here · in the queue").assertIsDisplayed()
    onNodeWithText("Scenery").assertIsDisplayed()
    onNodeWithText("from the grid · item 3").assertIsDisplayed()
  }

  @Test
  fun aFindTappedInTheSheetIsShown() = runComposeUiTest {
    setContent { SankakuTheme { FoundHereChip(x, artistX, visible = true, touch = true, tabs = tabs, deck = deck) } }
    onNodeWithTag(FOUND_HERE_CHIP).performClick()

    onNodeWithText("Artist Y").performClick()
    waitForIdle()

    runOnIdle { assertEquals(find("Artist Y"), tabs.activeTab) }
  }

  @Test
  fun sortTheseRunsTheDeckOverJustThose() = runComposeUiTest {
    setContent { SankakuTheme { FoundHereChip(x, artistX, visible = true, touch = true, tabs = tabs, deck = deck) } }
    onNodeWithTag(FOUND_HERE_CHIP).performClick()

    onNodeWithText(sortTheseLabel(2)).performClick()
    waitForIdle()

    runOnIdle {
      assertTrue(deck.running)
      assertEquals(2, deck.total)
      assertEquals(find("Scenery"), deck.card)
      assertEquals(x, deck.goesOnTo)
    }
  }

  @Test
  fun noChipWhileHiddenOrWithoutFinds() = runComposeUiTest {
    setContent {
      SankakuTheme {
        FoundHereChip(x, artistX, visible = false, touch = true, tabs = tabs, deck = deck)
        FoundHereChip(find("Landscape"), landscape, visible = true, touch = true, tabs = tabs, deck = deck)
      }
    }

    onNodeWithTag(FOUND_HERE_CHIP).assertDoesNotExist()
  }

  @Test
  fun theCardsButtonsSortOrGoOn() = runComposeUiTest {
    runOnIdle { tabs.next() }
    setContent { SankakuTheme { BlockFindsCard(upNext, privacy = null) } }

    onNodeWithText("LEAVING ARTIST X").assertIsDisplayed()
    onNodeWithText("2 found on Artist X").assertIsDisplayed()
    onNodeWithText("Scenery").assertIsDisplayed()
    onNodeWithText("$NOT_NOW · next: Landscape").performClick()

    runOnIdle {
      assertNull(finds.offer)
      assertEquals(find("Landscape"), tabs.activeTab)
    }
  }

  @Test
  fun sortThemNowStartsTheDeckGoingOnToTheNextItem() = runComposeUiTest {
    runOnIdle { tabs.next() }
    setContent { SankakuTheme { BlockFindsCard(upNext, privacy = null) } }

    onNodeWithText(SORT_THEM_NOW).performClick()

    runOnIdle {
      assertNull(finds.offer)
      assertTrue(deck.running)
      assertEquals(find("Landscape"), deck.goesOnTo)
    }
  }

  @Test
  fun aFourthFindIsAndOneMore() = runComposeUiTest {
    runOnIdle {
      tabs.activate(x.id)
      navigator.openInNewTab(Route.Grid(listOf("sky")))
      navigator.openInNewTab(Route.Grid(listOf("cloud")))
      tabs.activate(tabs.tabs.value.last { it.foundOn != null }.id)
      tabs.activate(x.id)
      tabs.next()
    }
    setContent { SankakuTheme { BlockFindsCard(upNext, privacy = null) } }

    onNodeWithText("4 found on Artist X").assertIsDisplayed()
    onNodeWithText("and 1 more").assertIsDisplayed()
  }

  @Test
  fun talkBackHearsAPaneWhoseHeadingHasBothAnswersAndTheWayBack() = runComposeUiTest {
    runOnIdle { tabs.next() }
    setContent { SankakuTheme { BlockFindsCard(upNext, privacy = null) } }

    val pane = onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "2 found on Artist X"))
    pane.assertExists()
    val heading = onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions))
    val config = heading.fetchSemanticsNode().config
    assertTrue(config.contains(SemanticsProperties.Heading))
    val actions = config.getOrNull(SemanticsActions.CustomActions).orEmpty()
    assertEquals(listOf(SORT_THEM_NOW, "$NOT_NOW · next: Landscape", PREVIOUS_ITEM), actions.map { it.label })

    runOnIdle { actions.last().action() }
    runOnIdle {
      assertNull(finds.offer)
      assertEquals(x, tabs.activeTab)
    }
  }

  private fun skyWithCloudAndSun(
    moveRules: MoveRules = MoveRules.ofThisPlatform,
  ): Pair<TabsController, BlockFinds> {
    val controller = TabsController(moveRules = moveRules)
    val nav = TabsNavigator(controller)
    val blockFinds = BlockFinds(controller, SortDeck(controller, ClosedTabUndo(controller)))
    val sky = Route.Grid(listOf("sky"))
    val cloud = Route.Grid(listOf("cloud"))
    val sun = Route.Grid(listOf("sun"))
    nav.goTo(sky)
    controller.activeTab.markTouched(sky)
    nav.openInNewTab(cloud)
    nav.openInNewTab(sun)
    return controller to blockFinds
  }

  private fun assertSkyFindsCardLeavesCloudOut(controller: TabsController, blockFinds: BlockFinds) = runComposeUiTest {
    setContent { SankakuTheme { BlockFindsCard(noUpNext(controller, finds = blockFinds), privacy = null) } }

    onNodeWithText("1 found on Sky").assertIsDisplayed()
    onNodeWithText("Sun").assertIsDisplayed()
    onNodeWithText("Cloud").assertDoesNotExist()
    onNodeWithText("$NOT_NOW · next: Sun").assertIsDisplayed()
  }

  @Test
  fun neverShownLaterOpensStayOnTheFindsCard() = runComposeUiTest {
    val (controller, blockFinds) = skyWithCloudAndSun()
    runOnIdle { controller.next() }
    setContent { SankakuTheme { BlockFindsCard(noUpNext(controller, finds = blockFinds), privacy = null) } }

    onNodeWithText("2 found on Sky").assertIsDisplayed()
    onNodeWithText("Cloud").assertIsDisplayed()
    onNodeWithText("Sun").assertIsDisplayed()
    onNodeWithText("$NOT_NOW · next: Cloud").assertIsDisplayed()
  }

  @Test
  fun aFindMovedThroughInOpeningOrderLeavesTheCardsListAndCount() = runComposeUiTest {
    val (controller, blockFinds) = skyWithCloudAndSun()
    assertEquals(listOf("Cloud", "Sun"), blockFinds.newFinds(listOf("sky")).map { it.title })
    val sky = controller.tabs.value.single { it.title == "Sky" }.id
    val cloud = controller.tabs.value.single { it.title == "Cloud" }.id
    runOnIdle {
      controller.jumpTo(cloud)
      controller.next()
      assertEquals("Sun", controller.activeTab.title)
      controller.activate(sky)
      controller.next()
    }
    setContent { SankakuTheme { BlockFindsCard(noUpNext(controller, finds = blockFinds), privacy = null) } }

    onNodeWithText("1 found on Sky").assertIsDisplayed()
    onNodeWithText("Sun").assertIsDisplayed()
    onNodeWithText("Cloud").assertDoesNotExist()
  }

  @Test
  fun aFindMovedThroughLeavesTheCardsListAndCount() {
    val (controller, blockFinds) = skyWithCloudAndSun()
    assertEquals(listOf("Cloud", "Sun"), blockFinds.newFinds(listOf("sky")).map { it.title })
    controller.showAtStart(controller.tabs.value.single { it.title == "Cloud" }.id)
    controller.next()
    assertEquals("Sky", controller.activeTab.title)
    controller.next()

    assertSkyFindsCardLeavesCloudOut(controller, blockFinds)
  }

  @Test
  fun aFindMovedThroughByTheViewerSteppingPastItsLastPostLeavesTheCardsListAndCount() {
    val (controller, blockFinds) = skyWithCloudAndSun(MoveRules.Path)
    assertEquals(listOf("Cloud", "Sun"), blockFinds.newFinds(listOf("sky")).map { it.title })
    controller.showAtStart(controller.tabs.value.single { it.title == "Cloud" }.id)

    phoneViewerTest {
      showViewer(controller, ViewerPosts.unzoomablePicture)
      openToPeek()
      val swipe = Offset(-30f, 0f)
      press(pictureAboveTheSheet()).apply { repeat(10) { moveBy(swipe) } }.lift()
      frames(60)
      assertTrue(endPageShown())
      press(endPage().center).apply { repeat(10) { moveBy(swipe) } }.lift()
      frames(60)
      assertEquals("Sky", controller.activeTab.title)
    }

    controller.next()

    assertSkyFindsCardLeavesCloudOut(controller, blockFinds)
  }
}
