package dev.marzahn.sankaku.tabs

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.features.grid.GridScreenFixture
import org.junit.jupiter.api.Tag
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

@Tag("heavy")
@Tag("queue")
@OptIn(ExperimentalTestApi::class)
class RunViewerDetourTest {
  private val fixture = GridScreenFixture(grid = Route.Grid(emptyList()), images = true)

  @BeforeTest
  fun start() = fixture.start()

  @AfterTest
  fun stop() = fixture.stop()

  @Test
  fun backFromTheGridResumesTheRunAfterClosingItsViewer() = checkReturn { tabs ->
    TabsNavigator(tabs).goBack()
  }

  @Test
  fun movingOnFromTheGridResumesTheRunAfterClosingItsViewer() = checkReturn { tabs ->
    assertTrue(noUpNext(tabs).forward())
  }

  private fun checkReturn(leaveGrid: (TabsController) -> Unit) = runDesktopComposeUiTest(width = 1280, height = 832) {
    with(fixture) {
      showGrid()
      val browse = tabs.activeTab
      val posts = runOnIdle { (1..3).map { tabs.keepInto(browse, "fixture-$it") } }
      openBrowseViewer()
      startRunAndMoveOnTwice(posts)
      jumpBackToBrowse(browse)
      stepAndCloseViewer()
      runOnIdle {
        assertSame(browse, tabs.activeTab)
        leaveGrid(tabs)
        tabs.assertRunResumed(posts)
      }
    }
  }

  private fun ComposeUiTest.openBrowseViewer() = with(fixture) {
    cursorTo(5)
    press(Key.Spacebar)
    assertTrue(viewerOpen(), "Browse must have its grid viewer open before leaving")
    assertEquals(5, viewerPost())
  }

  private fun ComposeUiTest.startRunAndMoveOnTwice(posts: List<TabState>) = with(fixture) {
    runOnIdle {
      val search = tabs.openSource("tag")
      val recent = List(2) { tabs.keepInto(search, "recent$it") }
      tabs.startKeptRun((recent + posts).map { it.id }, recent.first().id)
      repeat(2) { assertTrue(tabs.next()) }
    }
    assertFalse(viewerOpen())
    runOnIdle { assertSame(posts.first(), tabs.activeTab) }
  }

  private fun ComposeUiTest.jumpBackToBrowse(browse: TabState) = with(fixture) {
    runOnIdle { tabs.jumpTo(browse.id) }
    assertTrue(viewerOpen())
    assertEquals(5, viewerPost())
  }

  private fun ComposeUiTest.stepAndCloseViewer() = with(fixture) {
    press(Key.D)
    assertEquals(6, viewerPost())
    press(Key.Escape)
    assertFalse(viewerOpen())
    assertEquals(6, cursorPost())
  }

  private fun TabsController.assertRunResumed(posts: List<TabState>) {
    assertSame(posts.first(), activeTab)
    assertEquals(KeptRunKind.Kept, keptRunKind())
    assertEquals("3 of 5", runPillText(KeptRunKind.Kept, checkNotNull(runProgress())).figures)
    assertTrue(next())
    assertSame(posts[1], activeTab)
  }
}
