package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.junit.jupiter.api.Tag
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("queue")
class HeldWhileTest {
  private var leaving by mutableStateOf(false)
  private var queue by mutableStateOf("before")
  private var shown = ""
  private val built = mutableListOf<String>()

  @Test
  fun aPageOnItsWayOutKeepsWhatItShowsAndBuildsNothingNew() = runDesktopComposeUiTest {
    setContent {
      shown = heldWhile(leaving) { queue.also(built::add) }
    }
    waitForIdle()

    runOnIdle {
      leaving = true
      queue = "after"
    }
    waitForIdle()
    assertEquals("before", shown)
    assertEquals(listOf("before"), built)

    leaving = false
    waitForIdle()
    assertEquals("after", shown)
  }
}
