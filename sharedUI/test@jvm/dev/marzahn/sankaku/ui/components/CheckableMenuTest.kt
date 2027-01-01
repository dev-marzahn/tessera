package dev.marzahn.sankaku.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import kotlin.test.Test
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("components")
class CheckableMenuTest {
  private val checked = mutableStateMapOf("Image" to true, "Video" to false, "GIF" to false)

  private fun SemanticsNodeInteractionsProvider.item(name: String) = onNodeWithText(name).assertIsDisplayed()

  @Test
  fun itemsShowAndCheckAndUncheckWhileTheMenuStaysOpen() = runComposeUiTest {
    setContent {
      SankakuTheme {
        GroupedMenu(expanded = true, onDismissRequest = {}) {
          MenuGroup(index = 0, count = 1) {
            checked.keys.sorted().forEach { name ->
              MenuCheck(checked.getValue(name), onCheckedChange = { checked[name] = it }) { Text(name) }
            }
          }
        }
      }
    }
    item("Image").assertIsSelected()
    item("Video").assertIsNotSelected()
    item("GIF").assertIsNotSelected()

    item("Video").performClick()
    item("Video").assertIsSelected()
    item("Image").assertIsSelected()

    item("Image").performClick()
    item("Image").assertIsNotSelected()
    item("Video").assertIsSelected()
  }
}
