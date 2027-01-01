package dev.marzahn.sankaku.features.grid

import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("viewer")
class CardDismissTest {
  private val spec = tween<Float>(300)

  @Test
  fun dragFollowsTheFingerButNeverAboveRest() = runComposeUiTest {
    lateinit var dismiss: CardDismiss
    setContent { dismiss = rememberCardDismiss(ViewerOpening.Overlay(1), spec) { false } }

    runOnIdle { dismiss.dragBy(300f) }
    assertEquals(300f, runOnIdle { dismiss.offset })
    assertEquals(0.5f, runOnIdle { dismiss.fraction(600f) })
    runOnIdle { dismiss.dragBy(-500f) }
    assertEquals(0f, runOnIdle { dismiss.offset })
    runOnIdle { dismiss.pullTo(900f) }
    assertEquals(1f, runOnIdle { dismiss.fraction(600f) })
    assertEquals(0f, runOnIdle { dismiss.fraction(0f) })
  }

  @Test
  fun letGoShortOfClosingSpringsBackAndADragStopsTheSpring() = runComposeUiTest {
    mainClock.autoAdvance = false
    lateinit var dismiss: CardDismiss
    setContent { dismiss = rememberCardDismiss(ViewerOpening.Overlay(1), spec) { false } }

    runOnIdle {
      dismiss.dragBy(200f)
      dismiss.springBack()
    }
    mainClock.advanceTimeBy(100)
    runOnIdle { dismiss.dragBy(10f) }
    val caught = runOnIdle { dismiss.offset }
    assertTrue(caught in 11f..199f, "caught while springing back, at $caught")
    mainClock.advanceTimeBy(500)
    assertEquals(caught, runOnIdle { dismiss.offset })

    runOnIdle { dismiss.springBack() }
    mainClock.advanceTimeBy(500)
    assertEquals(0f, runOnIdle { dismiss.offset })
  }

  @Test
  fun aCardHeldByADragStartsBackWhenTheCloseStartsNotOnTheLift() = runComposeUiTest {
    mainClock.autoAdvance = false
    lateinit var dismiss: CardDismiss
    var closing = false
    setContent { dismiss = rememberCardDismiss(ViewerOpening.Overlay(1), spec) { closing } }

    runOnIdle {
      dismiss.dragBy(200f)
      closing = true
      dismiss.closeStarted()
      dismiss.dragBy(100f)
    }
    mainClock.advanceTimeBy(100)
    val midClose = runOnIdle { dismiss.offset }
    assertTrue(midClose < 200f, "the card was still held at $midClose px with the finger down, after the close began")
    mainClock.advanceTimeBy(500)
    assertEquals(0f, runOnIdle { dismiss.offset })
    assertFalse(runOnIdle { dismiss.letGo() }, "the finger's lift let go of a card the close already released")
  }

  @Test
  fun closingLeavesACardNoDragHoldsWhereItIs() = runComposeUiTest {
    lateinit var dismiss: CardDismiss
    setContent { dismiss = rememberCardDismiss(ViewerOpening.Overlay(1), spec) { false } }

    runOnIdle {
      dismiss.dragBy(200f)
      assertTrue(dismiss.letGo())
      dismiss.closeStarted()
    }
    waitForIdle()
    assertEquals(200f, runOnIdle { dismiss.offset })
  }

  @Test
  fun aReopenWhileClosingStartsWithTheCardWhole() = runComposeUiTest {
    mainClock.autoAdvance = false
    var opening by mutableIntStateOf(1)
    lateinit var dismiss: CardDismiss
    setContent { dismiss = rememberCardDismiss(ViewerOpening.Overlay(opening), spec) { false } }

    runOnIdle { dismiss.dragBy(400f) }
    val closing = dismiss
    mainClock.advanceTimeByFrame()
    assertSame(closing, dismiss)
    assertEquals(400f, runOnIdle { dismiss.offset })

    runOnIdle { opening = 2 }
    mainClock.advanceTimeByFrame()
    assertNotSame(closing, dismiss)
    assertEquals(0f, runOnIdle { dismiss.offset })
    assertEquals(0f, runOnIdle { dismiss.fraction(1000f) })
  }

  @Test
  fun aReopenStopsTheLastOpeningsSpring() = runComposeUiTest {
    mainClock.autoAdvance = false
    var opening by mutableIntStateOf(1)
    lateinit var dismiss: CardDismiss
    setContent { dismiss = rememberCardDismiss(ViewerOpening.Overlay(opening), spec) { false } }

    runOnIdle {
      dismiss.pullTo(300f)
      dismiss.springBack()
    }
    mainClock.advanceTimeBy(100)
    val last = dismiss
    runOnIdle { opening = 2 }
    mainClock.advanceTimeByFrame()
    val at = runOnIdle { last.offset }
    assertTrue(at in 1f..299f, "reopened while springing back, at $at")
    mainClock.advanceTimeBy(500)
    assertEquals(at, runOnIdle { last.offset })
    assertEquals(0f, runOnIdle { dismiss.offset })
  }
}
