package dev.marzahn.sankaku.tabs

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import org.junit.jupiter.api.Tag
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("queue")
class QueueWallScrollbarTest : QueueWallOnAPhone() {
  private fun twelveSourcesOfSixPosts() {
    repeat(12) { sourceWithPosts("artist_$it", posts = 6) }
    tabs.activate(tabs.tabs.value.first().id)
  }

  private fun ComposeUiTest.dragTheScrollbarToItsEnd() {
    onNodeWithTag(SCRUBBER_TAG).performTouchInput { down(center) }
    moveTheHeldScrollbar(step = 100f)
  }

  private fun ComposeUiTest.moveTheHeldScrollbar(step: Float) {
    onNodeWithTag(SCRUBBER_TAG).performTouchInput {
      repeat(20) { moveBy(Offset(0f, step), delayMillis = 16) }
    }
    waitForIdle()
  }

  @Test
  fun draggingTheScrollbarToItsEndNamesTheLastSourceAndShowsIt() {
    twelveSourcesOfSixPosts()

    onPhone {
      onNodeWithTag(SCRUBBER_MARK_TAG).assertExists()
      dragTheScrollbarToItsEnd()

      onNodeWithText("of 13 · 6 kept", substring = true).assertIsDisplayed()
      onNodeWithContentDescription("artist_11-5", substring = true).assertIsDisplayed()

      onNodeWithTag(SCRUBBER_TAG).performTouchInput { up() }
      onNodeWithText("of 13", substring = true).assertDoesNotExist()
    }
  }

  @Test
  fun draggingTheScrollbarBackUpShowsTheFirstSource() {
    twelveSourcesOfSixPosts()

    onPhone {
      dragTheScrollbarToItsEnd()
      onNodeWithTag(SCRUBBER_TAG).performTouchInput { moveBy(Offset(0f, -2000f)) }

      onNodeWithContentDescription("artist_0-5", substring = true).assertIsDisplayed()
      onNodeWithContentDescription("artist_11-5", substring = true).assertDoesNotExist()
    }
  }

  @Test
  fun theUndoLineGoesWhileTheScrollbarIsStillHeld() {
    twelveSourcesOfSixPosts()

    onPhone {
      closeByItsAction("artist_0-0")
      onNodeWithText("Closed “artist_0-0”").assertExists()

      dragTheScrollbarToItsEnd()

      onNodeWithText("Closed “artist_0-0”").assertDoesNotExist()
      assertEquals("artist_0-0", undo.pending.value?.closed?.title)
    }
  }

  @Test
  fun theScrollbarReachesTheLastDividerAtALargeFont() {
    repeat(60) { sourceWithPosts("artist_$it", posts = 0) }
    tabs.activate(tabs.tabs.value.first().id)

    onPhone(Phone(fontScale = 2f)) {
      dragTheScrollbarToItsEnd()
      onNodeWithTag(SCRUBBER_TAG).performTouchInput { up() }

      divider("Artist 59").assertIsDisplayed()
    }
  }

  @Test
  fun theScrollbarNamesAndReachesTheFirstAndLastPartOfASearchUnderAFilterAndOnItsSide() {
    repeat(11) { sourceWithPosts("artist_$it", posts = 1) }
    sourceWithPosts("artist_11", posts = 60)
    tabs.activate(tabs.tabs.value.first().id)
    val firstPart = mapOf(QueueFilter.All to "2 of 13", QueueFilter.Unseen to "2 of 13 · 1 found")

    for (phone in listOf(Phone(), Phone(width = 915, height = 388))) {
      for ((choice, first) in firstPart) {
        filter = choice
        onPhone(phone) {
          searchFor("artist")
          dragTheScrollbarToItsEnd()
          onNodeWithText("13 of 13 · 60 found").assertIsDisplayed()
          onNodeWithContentDescription("artist_11-59", substring = true).assertIsDisplayed()

          moveTheHeldScrollbar(step = -100f)
          onNodeWithText(first).assertIsDisplayed()
        }
      }
    }
  }
}
