package dev.marzahn.sankaku.tabs

import androidx.compose.material3.Text
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import dev.marzahn.sankaku.EndCardOr
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.shell.BackOverrides
import dev.marzahn.sankaku.ui.Messages
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module

@OptIn(ExperimentalTestApi::class)
class DesktopKeptEndTest {
  private val tabs = TabsController()
  private val upNext = noUpNext(tabs)
  private val seen = SeenStore(InMemoryTextFile())
  private val overrides = BackOverrides()
  private var queueListOpened = 0

  init {
    startKoin {
      modules(
        module {
          single { tabs }
          single<TabPosts> { TabPosts.None }
          single { PrivacySettings(InMemoryTextFile()) }
          single { ClearViewed(tabs, seen, ClearedUndoOnTopLine(ClosedTabUndo(tabs), Messages())) }
        },
      )
    }
  }

  @AfterTest
  fun stop() {
    stopKoin()
  }

  private fun ComposeUiTest.showDesktop() {
    setContent {
      SankakuTheme {
        EndCardOr(upNext, openQueueList = { queueListOpened++ }, overrides = overrides, leftovers = EndLeftoverSources(seen)) {
          Text("the tab")
        }
      }
    }
    waitForIdle()
  }

  private fun keptPostsThenALastSource(): List<TabState> {
    val source = tabs.openSource("artist_a")
    val kept = listOf("p1", "p2").map { tabs.keepInto(source, it) }
    tabs.activate(tabs.openSource("last", shown = true).id)
    return kept
  }

  private fun ComposeUiTest.moveOnToTheKeptEnd() {
    repeat(2) { upNext.cycle(forward = true) }
    waitForIdle()
    assertEquals(UpNextCard.KeptEnd, upNext.card)
  }

  @Test
  fun toTheQueueOpensTheDesktopQueueList() = runComposeUiTest {
    val kept = keptPostsThenALastSource()
    tabs.startKeptRun(kept.map { it.id }, kept.first().id)
    showDesktop()
    moveOnToTheKeptEnd()

    onNodeWithText(TO_THE_QUEUE).performClick()
    waitForIdle()

    assertEquals(1, queueListOpened)
    assertNull(upNext.card)
    assertNull(tabs.keptPlace())
  }

  @Test
  fun backOnTheKeptEndOfARunStartedOnTheEndCardReturnsToIt() = runComposeUiTest {
    keptPostsThenALastSource()
    showDesktop()
    upNext.cycle(forward = true)
    waitForIdle()
    val last = tabs.activeTab
    onNodeWithText("2 kept posts not seen").performClick()
    waitForIdle()
    assertNotNull(tabs.keptPlace())
    moveOnToTheKeptEnd()

    runOnIdle { assertTrue(overrides.back()) }
    waitForIdle()

    assertEquals(UpNextCard.End, upNext.card)
    assertEquals(last.id, tabs.activeTab.id)
    assertNull(tabs.keptPlace())
  }

  @Test
  fun backOnTheKeptEndOfAnyOtherRunLeavesTheCard() = runComposeUiTest {
    val kept = keptPostsThenALastSource()
    tabs.startKeptRun(kept.map { it.id }, kept.first().id)
    showDesktop()
    moveOnToTheKeptEnd()

    runOnIdle { assertTrue(overrides.back()) }
    waitForIdle()

    assertNull(upNext.card)
    assertNull(tabs.keptPlace())
    onNodeWithText("the tab").assertExists()
  }
}
