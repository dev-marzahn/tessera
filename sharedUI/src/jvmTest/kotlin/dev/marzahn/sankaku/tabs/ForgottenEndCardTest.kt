package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.marzahn.sankaku.EndCardOr
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.shell.BackOverrides
import dev.marzahn.sankaku.testing.runCompositionWithoutUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

@OptIn(ExperimentalCoroutinesApi::class)
class ForgottenEndCardTest {
  private class ResumedWindow : LifecycleOwner {
    override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
  }

  private val time = TestTimeSource()
  private val tabs = TabsController()
  private val privacy = PrivacySettings(InMemoryTextFile())
  private val deck = SortDeck(tabs, ClosedTabUndo(tabs))
  private val upNext = noUpNext(tabs, privacy, deck)
  private val start = queueStart(tabs, privacy, time, deck = deck, upNext = upNext)

  @BeforeTest
  fun runMainOnTheTestThread() = Dispatchers.setMain(StandardTestDispatcher())

  @AfterTest
  fun resetMain() = Dispatchers.resetMain()

  private fun showTheEndCard(): TabState {
    val last = tabs.openSource("last", shown = true)
    upNext.forward()
    assertEquals(UpNextCard.End, upNext.card)
    return last
  }

  private fun goThroughKeptPostsFromTheEndCard(): TabState {
    val source = tabs.openSource("artist")
    val kept = listOf("p1", "p2").map { tabs.keepInto(source, it) }
    val last = showTheEndCard()
    upNext.goThroughKeptFromEndCard(kept, kept.first())
    assertEquals(last.id, tabs.runEndCard())
    return last
  }

  private fun sortFromTheEndCard(): TabState {
    tabs.openSource("new")
    val last = showTheEndCard()
    upNext.sort()
    assertEquals(last.id, deck.runEndCard())
    return last
  }

  private fun startAgain() {
    start.left()
    time += QueueStart.AWAY + 1.seconds
    start.returned()
  }

  @Test
  fun aStartForgetsTheKeptRunAndItsEndCard() {
    goThroughKeptPostsFromTheEndCard()

    startAgain()

    assertNull(tabs.keptPlace())
    assertNull(tabs.runEndCard())
  }

  @Test
  fun aStartForgetsTheSortRunAndItsEndCard() {
    sortFromTheEndCard()

    startAgain()

    assertFalse(deck.running)
    assertNull(deck.runEndCard())
  }

  @Test
  fun aNewSortRunForgetsTheEndCardOfTheLast() {
    sortFromTheEndCard()

    deck.start()

    assertTrue(deck.running)
    assertNull(deck.runEndCard())
  }

  @Test
  fun backFromASortRunWhoseEndCardsTabClosedGoesToTheQueuePage() {
    val last = sortFromTheEndCard()
    tabs.close(last.id)

    assertEquals(RunOrigin.QueuePage, upNext.endSort(back = true))
    assertNull(upNext.card)
  }

  @Test
  fun closingTheEndCardsTabDuringAKeptRunTakesItsBackAway() = runCompositionWithoutUi {
    val last = goThroughKeptPostsFromTheEndCard()
    val overrides = BackOverrides()
    val window = ResumedWindow()
    setContent {
      CompositionLocalProvider(LocalLifecycleOwner provides window) {
        EndCardOr(upNext, openQueueList = {}, overrides = overrides, leftovers = null) {}
      }
    }
    assertTrue(overrides.active)

    change { tabs.close(last.id) }

    assertFalse(overrides.active)
    assertNotNull(tabs.keptPlace())
  }
}
