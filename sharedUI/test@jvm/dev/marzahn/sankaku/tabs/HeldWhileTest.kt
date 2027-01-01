package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.marzahn.sankaku.testing.runCompositionWithoutUi
import org.junit.jupiter.api.Tag
import kotlin.test.Test
import kotlin.test.assertEquals

@Tag("queue")
class HeldWhileTest {
  private var leaving by mutableStateOf(false)
  private var queue by mutableStateOf<String?>("before")
  private var shown: String? = ""

  private fun assertAPageOnItsWayOutKeeps(value: String?) = runCompositionWithoutUi {
    queue = value
    setContent { shown = heldWhile(leaving, queue) }

    change {
      leaving = true
      queue = "after"
    }
    assertEquals(value, shown)

    change { leaving = false }
    assertEquals("after", shown)
  }

  @Test
  fun aPageOnItsWayOutKeepsWhatItShows() = assertAPageOnItsWayOutKeeps("before")

  @Test
  fun aPageOnItsWayOutKeepsShowingNothing() = assertAPageOnItsWayOutKeeps(null)
}
