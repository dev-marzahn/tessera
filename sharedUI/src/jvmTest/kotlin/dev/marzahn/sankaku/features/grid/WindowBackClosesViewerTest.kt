package dev.marzahn.sankaku.features.grid

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.marzahn.sankaku.WindowBackInput
import dev.marzahn.sankaku.shell.BackOverrides
import org.junit.jupiter.api.Tag
import org.koin.core.context.GlobalContext
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("viewer")
class WindowBackClosesViewerTest {
  private val fixture = GridScreenFixture()

  @BeforeTest
  fun start() = fixture.start()

  @AfterTest
  fun stop() = fixture.stop()

  @Test
  fun theWindowsBackClosesTheViewerBeforeGoingBackInTheQueue() = runDesktopComposeUiTest(width = 1280, height = 832) {
    with(fixture) {
      val window = WindowBackInput()
      var wentBack = 0
      showGrid { window.Window(goBack = { wentBack++ }, overrides = GlobalContext.get().get<BackOverrides>()) }
      cursorTo(1)
      press(Key.Spacebar)
      assertTrue(viewerOpen())

      runOnIdle { window.back() }
      waitForIdle()

      assertFalse(viewerOpen(), "the window's Back didn't close the viewer")
      assertEquals(0, wentBack)
      runOnIdle { window.back() }
      waitForIdle()
      assertEquals(1, wentBack)
    }
  }
}
