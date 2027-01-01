package dev.marzahn.sankaku.shell

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import dev.marzahn.sankaku.tabs.BOOKS_TITLE
import dev.marzahn.sankaku.tabs.SETTINGS_TITLE
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue
import dev.marzahn.sankaku.testing.awaitUntil
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("shell")
class SidebarLargeFontTest {
  private val fixture = TestKoin()

  @BeforeTest
  fun startFixtureKoin() = fixture.start()

  @AfterTest
  fun stop() = fixture.stop()

  @Test
  fun theEntriesScrollAndSettingsAndSignInStayPinned() = runDesktopComposeUiTest(width = 360, height = 420) {
    setContent {
      CompositionLocalProvider(LocalDensity provides Density(1f, fontScale = 2f)) {
        SankakuTheme { Sidebar(open = true, onClose = {}) }
      }
    }
    waitForIdle()

    val settings = onNodeWithText(SETTINGS_TITLE).getUnclippedBoundsInRoot()
    assertTrue(settings.height >= 40.dp, "$settings")
    val signIn = onNodeWithText("Sign in", substring = true).getUnclippedBoundsInRoot()
    listOf(settings, signIn).forEach { assertTrue(it.top >= 0.dp && it.bottom <= 420.dp, "off screen: $it") }

    val books = onNodeWithText(BOOKS_TITLE)
    books.performScrollTo()
    waitForIdle()
    val shown = books.getUnclippedBoundsInRoot()
    assertTrue(shown.top >= 0.dp && shown.bottom <= settings.top, "books $shown, settings $settings")
  }

  @Test
  fun theMemoryReadoutShowsUnderSignIn() = runDesktopComposeUiTest(width = 360, height = 720) {
    setContent { SankakuTheme { Sidebar(open = true, onClose = {}, readMemory = { 300L * 1024 * 1024 }) } }
    awaitUntil { onAllNodesWithText("Memory usage 300.0 MB").fetchSemanticsNodes().isNotEmpty() }

    val memory = onNodeWithText("Memory usage 300.0 MB").getUnclippedBoundsInRoot()
    val signIn = onNodeWithText("Sign in", substring = true).getUnclippedBoundsInRoot()
    assertTrue(memory.top >= signIn.bottom && memory.bottom <= 720.dp, "memory $memory, sign in $signIn")
  }
}
