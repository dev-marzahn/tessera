package dev.marzahn.sankaku.tabs

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.marzahn.sankaku.MessagesEffect
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.dto.UserSummary
import dev.marzahn.sankaku.auth.AuthState
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.features.auth.SignInController
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.shell.rememberSessionExpiry
import dev.marzahn.sankaku.ui.Message
import dev.marzahn.sankaku.ui.Messages
import dev.marzahn.sankaku.ui.UserGestures
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.jupiter.api.Tag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("queue")
class LeavingBlockMessagesTest {
  private val tabs = TabsController()

  private val seen = SeenStore(InMemoryTextFile(), object : Clock {
    override fun now() = Clock.System.now() + 1.hours
  })
  private val messages = Messages()
  private val offer = BlockOffer()
  private val offerHost = SnackbarHostState()
  private val messagesHost = SnackbarHostState()
  private var keysBackToContent = 0

  private val offerShown: String? get() = offerHost.currentSnackbarData?.visuals?.message
  private val messageShown: String? get() = messagesHost.currentSnackbarData?.visuals?.message

  private fun post(id: String) = Route.Post(id, md5 = null, originTags = emptyList(), label = id, rating = "s")

  private fun keep(id: String, from: String) = tabs.openInBlock(listOf(Route.Grid(listOf(from), at = id), post(id)))

  private fun id(title: String) = tabs.tabs.value.single { it.title == title }.id

  init {
    tabs.open(Route.Grid(listOf("landscape")), background = false)
    keep("l1", "landscape")
    keep("l2", "landscape")
    tabs.open(Route.Grid(listOf("cat")), background = false)
    keep("c1", "cat")
    seen.record("l1", null)
    seen.record("l2", null)
  }

  private fun clearViewed() = ClearViewed(tabs, seen, ClearedUndoOnTopLine(ClosedTabUndo(tabs), Messages()))

  private fun ComposeUiTest.showWithMessages() {
    val auth = MutableStateFlow<AuthState>(AuthState.SignedIn(UserSummary("1", "me")))
    setContent {
      MessagesEffect(
        messagesHost,
        UserGestures(),
        rememberSessionExpiry(auth),
        messages,
        SignInController(),
        afterAction = {},
      )
      LeavingBlockMessages(offer, offerHost, afterAction = { keysBackToContent++ }, tabs, seen, clearViewed(), messages)
    }
  }

  private fun ComposeUiTest.leaveLandscape() {
    tabs.activate(id("l2"))
    waitForIdle()
    tabs.activate(id("Cat"))
    waitForIdle()
    assertEquals(id("Landscape"), offer.pending)
  }

  private fun ComposeUiTest.leaveLandscapeOnTheClock() {
    tabs.activate(id("l2"))
    waitForIdle()
    mainClock.autoAdvance = false
    tabs.activate(id("Cat"))
    advanceFrameByFrame(3 * FRAME)
    assertEquals(id("Landscape"), offer.pending)
  }

  @Test
  fun clearViewedTakingTheShownPostOutOfItsBlockOffersNothing() = runComposeUiTest {
    setContent {
      LeavingBlockMessages(
        offer,
        offerHost,
        afterAction = {},
        tabs,
        seen,
        ClearViewed(tabs, seen, ClearedUndoOnTopLine(ClosedTabUndo(tabs), messages)),
        messages,
      )
    }
    tabs.activate(id("l2"))
    waitForIdle()

    ClearViewed(tabs, seen, ClearedUndoOnTopLine(ClosedTabUndo(tabs), messages))()
    waitForIdle()

    assertEquals(id("Cat"), tabs.active.value)
    assertNull(offer.pending)
    assertEquals(emptySet(), offer.offered)
  }

  @Test
  fun swipingPastTheLastKeptPostOffersToClearItWithTheSeenOnes() = runComposeUiTest {
    tabs.open(Route.Grid(listOf("dog")), background = false)
    val shown = mutableListOf<Message>()
    setContent {
      LaunchedEffect(messages) { messages.messages.collect { shown += it } }
      LeavingBlockMessages(offer, offerHost, afterAction = {}, tabs, seen, clearViewed(), messages)
    }
    tabs.activate(id("c1"))
    waitForIdle()

    tabs.next()
    waitForIdle()

    assertEquals(id("Dog"), tabs.active.value)
    assertEquals(true, tabs.tabs.value.single { it.title == "c1" }.later)
    assertEquals(listOf("Queue done · 1 for later" to "Clear viewed · 3"), shown.map { it.text to it.actionLabel })
  }

  @Test
  fun seeingTheLastKeptPostSaysNothingKeptIsLeft() = runComposeUiTest {
    tabs.open(Route.Grid(listOf("dog")), background = false)
    val shown = mutableListOf<Message>()
    setContent {
      LaunchedEffect(messages) { messages.messages.collect { shown += it } }
      LeavingBlockMessages(offer, offerHost, afterAction = {}, tabs, seen, clearViewed(), messages)
    }
    tabs.activate(id("c1"))
    waitForIdle()

    seen.record("c1", null)
    tabs.activate(id("Dog"))
    waitForIdle()

    assertEquals(
      listOf("Queue done · nothing kept is left" to "Clear viewed · 3"),
      shown.map { it.text to it.actionLabel },
    )
  }

  @Test
  fun anotherMessageShowsAlongsideTheOfferAndTenSecondsLaterBothStillShow() = runComposeUiTest {
    showWithMessages()
    leaveLandscapeOnTheClock()

    messages.show(Message("Cleared 2", actionLabel = "Undo"))
    advanceFrameByFrame(2 * FRAME)
    assertEquals("Cleared 2", messageShown)
    advanceFrameByFrame(10_000)

    assertEquals(id("Landscape"), offer.pending)
    assertEquals("Done with Landscape? · 2 seen", offerShown)
  }

  @Test
  fun theOfferEndsFifteenSecondsAfterItShows() = runComposeUiTest {
    showWithMessages()
    leaveLandscapeOnTheClock()
    advanceFrameByFrame(2 * FRAME)
    assertEquals("Done with Landscape? · 2 seen", offerShown)

    advanceFrameByFrame(OFFER_MILLIS - 500)
    assertEquals(id("Landscape"), offer.pending)
    advanceFrameByFrame(1_000)

    assertNull(offer.pending)
    assertNull(offerShown)
  }

  @Test
  fun leavingTheItemItShowedOnEndsTheOfferAtOnce() = runComposeUiTest {
    showWithMessages()
    leaveLandscapeOnTheClock()
    mainClock.advanceTimeBy(FRAME)

    tabs.activate(id("c1"))
    mainClock.advanceTimeBy(FRAME)

    assertNull(offer.pending)
    assertNull(offerShown)
  }

  @Test
  fun goingBackIntoTheBlockEndsTheOffer() = runComposeUiTest {
    showWithMessages()
    leaveLandscape()
    tabs.activate(id("Landscape"))
    waitForIdle()
    assertNull(offer.pending)
  }

  @Test
  fun takingTheOfferClosesTheBlock() = runComposeUiTest {
    showWithMessages()
    leaveLandscape()
    offer.take(tabs, messages)
    assertEquals(listOf("Browse", "Cat", "c1"), tabs.tabs.value.map { it.title })
  }

  @Test
  fun theOffersActionClosesTheBlockAndGivesTheKeysBackToTheContent() = runComposeUiTest {
    showWithMessages()
    leaveLandscapeOnTheClock()
    mainClock.advanceTimeBy(FRAME)

    runOnIdle { offerHost.currentSnackbarData?.performAction() }
    mainClock.advanceTimeBy(FRAME)

    assertNull(offer.pending)
    assertEquals(listOf("Browse", "Cat", "c1"), tabs.tabs.value.map { it.title })
    assertEquals(1, keysBackToContent)
  }
}
