package dev.marzahn.sankaku.tabs

import androidx.compose.animation.core.snap
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.marzahn.sankaku.testing.runCompositionWithoutUi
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
