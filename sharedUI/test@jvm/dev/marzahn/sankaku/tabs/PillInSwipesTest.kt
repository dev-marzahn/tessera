package dev.marzahn.sankaku.tabs

import androidx.compose.animation.core.snap
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.testing.runCompositionWithoutUi
import dev.marzahn.sankaku.ui.Tip
import dev.marzahn.sankaku.ui.Tips
import kotlinx.coroutines.test.TestScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PillInSwipesTest {
  private val here = TabId("here")

  private val swipe = QueueSwipeState(TestScope(), snap()) { true }.apply {
    ways = SwipeWays.Both
    width = 400
  }

  @Test
  fun aSwipeEitherWayLeavesThePillInPlaceAndPredictiveBackTakesItAlong() {
    swipe.start()
    assertFalse(swipe.isSwipedFrom(here))

    swipe.dragBy(-40f)
    assertTrue(swipe.isSwipedFrom(here))

    swipe.dragBy(80f)
    assertTrue(swipe.isSwipedFrom(here))

    swipe.pullBack(progress = 0.5f)
    assertFalse(swipe.isSwipedFrom(here))

    swipe.start()
    assertTrue(swipe.isSwipedFrom(here))
  }

  @Test
  fun aHiddenPillIsSeenOnASwipeButNotOnPredictiveBack() = runCompositionWithoutUi {
    var isHidden by mutableStateOf(true)
    lateinit var seen: BarSeen
    setContent {
      PillHiddenWhile({ isHidden }, swipe, on = here)
      seen = swipe.barSeenFrom(here, atRest = BarSeen.PillAndLine)
    }

    change { swipe.pullBack(progress = 0.5f) }
    assertEquals(BarSeen.Nothing, seen)

    change {
      swipe.start()
      swipe.dragBy(-40f)
    }
    assertEquals(BarSeen.PillAndLine, seen)

    change {
      isHidden = false
      swipe.abandon()
    }
    change { swipe.pullBack(progress = 0.5f) }
    assertEquals(BarSeen.PillAndLine, seen)
  }

  @Test
  fun aPillThatHidesAndComesBackRecomposesNothingAroundIt() = runCompositionWithoutUi {
    var hiddenBy by mutableStateOf(0f)
    var compositions = 0
    setContent {
      SideEffect { compositions++ }
      PillHiddenWhile({ hiddenBy > 0f }, swipe, on = here)
    }
    val atRest = compositions

    change { hiddenBy = 40f }
    assertTrue(here in swipe.itemsWithHiddenPill)
    change { hiddenBy = 0f }
    assertFalse(here in swipe.itemsWithHiddenPill)

    assertEquals(atRest, compositions)
  }

  @Test
  fun anItemIsOverAPictureUntilTheLastOfItsPictureScreensGoes() = runCompositionWithoutUi {
    var isOldViewerShown by mutableStateOf(true)
    var isNewViewerShown by mutableStateOf(true)
    setContent {
      if (isOldViewerShown) BarStandsOver(BarBackdrop.Picture, swipe, on = here)
      if (isNewViewerShown) BarStandsOver(BarBackdrop.Picture, swipe, on = here)
    }

    change { isOldViewerShown = false }
    assertEquals(BarBackdrop.Picture, swipe.barBackdropOf(here))

    change { isNewViewerShown = false }
    assertEquals(BarBackdrop.Page, swipe.barBackdropOf(here))
  }

  @Test
  fun aSwipeOverAPictureWithThePillHiddenAndATipWaitingBringsInThePillAndTheLine() = runCompositionWithoutUi {
    val tips = Tips(InMemoryTextFile(), touch = true)
    assertTrue(tips.offer(Tip.TabList))
    val upNext = noUpNext(TabsController(), tips = tips)
    lateinit var seen: BarSeen
    setContent {
      PillHiddenWhile({ true }, swipe, on = here)
      BarStandsOver(BarBackdrop.Picture, swipe, on = here)
      seen = swipe.barSeenFrom(here, upNext, blockOffer = null)
    }

    change {
      swipe.start()
      swipe.dragBy(-40f)
    }

    assertEquals(BarSeen.PillAndLine, seen)
  }

  @Test
  fun overABookFromAListTheSwipeLeavesDoneWithOutAsTheBarDoes() = runCompositionWithoutUi {
    val upNext = noUpNext(TabsController())
    val offer = BlockOffer().apply { show(LeavingBlock.Done(TabId("left"), "Left", seen = 0)) }
    var isBookShown by mutableStateOf(false)
    lateinit var seen: BarSeen
    setContent {
      if (isBookShown) BarStandsOver(BarBackdrop.ListedBook, swipe, on = here)
      seen = swipe.barSeenFrom(here, upNext, offer)
    }
    assertEquals(BarSeen.OnlyPill, seen)

    change { isBookShown = true }

    assertEquals(BarSeen.PillAndLine, seen)
  }

  @Test
  fun aTipThatGoesDuringASwipeDoesNotBringTheLineIntoItsWords() = runCompositionWithoutUi {
    var atRest by mutableStateOf(BarSeen.PillAndLine)
    lateinit var seen: BarSeen
    setContent { seen = swipe.barSeenFrom(here, atRest) }

    change { atRest = BarSeen.OnlyPill }
    change {
      swipe.start()
      swipe.dragBy(-40f)
    }
    change { atRest = BarSeen.PillAndLine }

    assertEquals(BarSeen.OnlyPill, seen)
  }
}
