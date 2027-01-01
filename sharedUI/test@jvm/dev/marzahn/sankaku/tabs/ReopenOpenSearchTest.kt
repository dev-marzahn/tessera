package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.existingPosition
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.queue.SourceKey
import dev.marzahn.sankaku.ui.Message
import dev.marzahn.sankaku.ui.Messages
import dev.marzahn.sankaku.ui.components.alreadySpoken
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
@Tag("queue")
class ReopenOpenSearchTest {
  private val demo = Route.Grid(listOf("tessera_demo"))
  private val demoKey = SourceKey.of(listOf("tessera_demo"))!!

  private fun post(id: String) = Route.Post(id, md5 = null, originTags = listOf("tessera_demo"), label = id)

  private fun TabsController.openDemoWithKeptPost(route: Route.Grid = demo): TabState {
    open(route, background = false)
    val source = activeTab
    openInBlock(listOf(Route.Grid(route.tags, at = "p1"), post("p1")))
    return source
  }

  @Test
  fun reopeningClosedEntryWhoseSearchWasReopenedFromKeptPostJumpsAndSaysAlreadyItem() = runTest {
    val messages = Messages()
    val shown = mutableListOf<Message>()
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { messages.messages.toList(shown) }
    val tabs = TabsController()
    val navigator = TabsNavigator(tabs, messages)
    val source = tabs.openDemoWithKeptPost()
    val closed = tabs.close(source.id)!!
    val kept = tabs.tabs.value.single { it.title == "p1" }
    tabs.activate(kept.id)

    navigator.goTo(Route.Grid(kept.closedSource!!))
    val open = tabs.tabs.value.single { it.sourceKey == demoKey }
    assertEquals(listOf(closed), tabs.closed.value)
    tabs.activate(tabs.tabs.value.first().id)

    val outcome = tabs.reopenSaying(closed, messages, touch = true)

    val expectedPosition = existingPosition(tabs.tabs.value, tabs.tabs.value.indexOf(open))
    assertEquals(TabsController.Reopened.AlreadyOpen(open.id, expectedPosition), outcome)
    assertEquals(open.id, tabs.active.value)
    assertEquals(1, tabs.tabs.value.count { it.sourceKey == demoKey })
    assertEquals(listOf("Already item $expectedPosition"), shown.map { it.text })
    assertEquals(listOf(closed), tabs.closed.value)
    assertEquals(open.id, kept.block)
    assertNull(kept.closedSource)
  }

  @Test
  fun desktopReopenLatestAfterReopeningFromKeptPostJumpsAndSaysAlreadyTab() = runTest {
    val messages = Messages()
    val shown = mutableListOf<Message>()
    val pulses = mutableListOf<Set<TabId>>()
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { messages.messages.toList(shown) }
    val tabs = TabsController()
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { tabs.reopened.toList(pulses) }
    val navigator = TabsNavigator(tabs, messages)
    val undo = ClosedTabUndo(tabs, messages = messages)
    val source = tabs.openDemoWithKeptPost(Route.Grid(listOf("order:popularity", "tessera_demo")))
    val closed = tabs.close(source.id)!!
    val kept = tabs.tabs.value.single { it.title == "p1" }
    tabs.activate(kept.id)

    navigator.goTo(Route.Grid(kept.closedSource!!))
    val open = tabs.tabs.value.single { it.sourceKey == demoKey }
    tabs.activate(tabs.tabs.value.first().id)

    assertTrue(undo.reopenLatest())

    val expectedPosition = existingPosition(tabs.tabs.value, tabs.tabs.value.indexOf(open))
    assertEquals(open.id, tabs.active.value)
    assertEquals(1, tabs.tabs.value.count { it.sourceKey == demoKey })
    assertEquals(listOf("Already in tab $expectedPosition"), shown.map { it.text })
    assertEquals(listOf(closed), tabs.closed.value)
    assertEquals(listOf(setOf(open.id)), pulses)
    assertEquals(open.id, kept.block)
    assertNull(kept.closedSource)
  }

  @Test
  fun reopeningClosedEntryWhoseSearchIsNotOpenRestoresInPlaceAndHeadsKeptPosts() = runTest {
    val messages = Messages()
    val shown = mutableListOf<Message>()
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { messages.messages.toList(shown) }
    val tabs = TabsController()
    val source = tabs.openDemoWithKeptPost()
    tabs.open(Route.Grid(listOf("other")), background = false)
    val closed = tabs.close(source.id)!!

    val outcome = tabs.reopenSaying(closed, messages, touch = true)

    val reopened = tabs.tabs.value.single { it.sourceKey == demoKey }
    val kept = tabs.tabs.value.single { it.title == "p1" }
    assertEquals(TabsController.Reopened.Restored(setOf(reopened.id)), outcome)
    assertEquals(listOf("Browse", "Tessera Demo", "p1", "Other"), tabs.tabs.value.map { it.title })
    assertEquals(reopened.id, tabs.active.value)
    assertEquals(reopened.id, kept.block)
    assertNull(kept.closedSource)
    assertTrue(tabs.closed.value.isEmpty())
    assertTrue(shown.isEmpty())
  }

  @Test
  fun bookSeriesBackStackSharesOneSourceKeyLookupAcrossOpenAndClosedTabs() {
    val routes = listOf(Route.Books(listOf("artist_x")), Route.BookSeries("s1", "Series 1", listOf("artist_x")))
    val tab = TabState(TabId("t1"), routes)

    assertEquals(sourceKeyOf(routes), tab.sourceKey)
    assertEquals(SourceKey.of(listOf(BOOKS_SEARCH, "artist_x")), tab.sourceKey)
  }

  @Test
  @Tag("heavy")
  fun queuePageKeepsReopenedSearchInRecentlyClosedAndJumpsOnTap() = runComposeUiTest {
    val messages = Messages()
    val shown = mutableListOf<String>()
    val seen = SeenStore(InMemoryTextFile())
    val privacy = PrivacySettings(InMemoryTextFile())
    val tabs = TabsController()
    val undo = ClosedTabUndo(tabs, messages = messages)
    val source = tabs.openDemoWithKeptPost()
    val closed = tabs.close(source.id)!!
    val kept = tabs.tabs.value.single { it.title == "p1" }
    tabs.activate(kept.id)
    TabsNavigator(tabs, messages).goTo(Route.Grid(kept.closedSource!!))
    val open = tabs.tabs.value.single { it.sourceKey == demoKey }
    tabs.activate(tabs.tabs.value.first().id)

    var dismissed = false
    setContent {
      LaunchedEffect(messages) {
        messages.messages.collect { shown += it.text }
      }
      SankakuTheme {
        PhoneQueuePage(
          onDismiss = { dismissed = true },
          controller = tabs,
          undo = undo,
          posts = TabPosts.None,
          privacy = privacy,
          seen = seen,
          interacted = { true },
          onInteract = {},
          folding = false,
        )
      }
    }
    waitForIdle()

    onNode(hasScrollAction()).performScrollToNode(hasText("Recently closed"))
    onNodeWithText("Recently closed").assertIsDisplayed()
    val reopenAction = SemanticsMatcher("reopen") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Reopen" }
    val closedRow = onNode(reopenAction and hasText("Tessera Demo"))
    closedRow.assertIsDisplayed()

    closedRow.performClick()
    waitForIdle()

    val expectedPosition = existingPosition(tabs.tabs.value, tabs.tabs.value.indexOf(open))
    assertTrue(dismissed)
    assertEquals(open.id, tabs.active.value)
    assertEquals(1, tabs.tabs.value.count { it.sourceKey == demoKey })
    assertEquals(listOf(closed), tabs.closed.value)
    assertEquals(listOf(alreadySpoken(expectedPosition)), shown)
  }
}
