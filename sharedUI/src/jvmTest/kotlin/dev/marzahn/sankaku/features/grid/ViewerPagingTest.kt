package dev.marzahn.sankaku.features.grid

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import dev.marzahn.sankaku.testing.CompositionWithoutUi
import dev.marzahn.sankaku.testing.runCompositionWithoutUi
import org.junit.jupiter.api.Tag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Tag("viewer")
class ViewerPagingTest {
  private var loaded by mutableIntStateOf(5)
  private var shown by mutableIntStateOf(0)
  private var openings by mutableIntStateOf(0)
  private val pager = PagerState { loaded + 1 }
  private var onTakenIn: (Int) -> Unit = {}
  private var onTold: (Int) -> Unit = {}

  private fun viewerTest(test: CompositionWithoutUi.() -> Unit) = runCompositionWithoutUi {
    setContent {
      val composed = shown
      KeepPagerOnPost(
        pager,
        index = composed,
        opening = ViewerOpening.Overlay(openings),
        loadedCount = loaded,
        onPageChosen = { page ->
          shown = page
          onTold(page)
        },
      )
      SideEffect { onTakenIn(composed) }
    }
    test()
  }

  private fun swipeLandsOn(page: Int) = pager.requestScrollToPage(page)

  private fun assertViewerIsOn(post: Int, page: Int = post) {
    assertEquals(page, pager.currentPage, "the page on screen")
    assertEquals(post, shown, "the post the app shows")
  }

  @Test
  fun aSecondSwipeStaysWhenItLandsAsTheAppTakesInTheFirst() = viewerTest {
    onTakenIn = { post -> if (post == 1) swipeLandsOn(2) }
    change { swipeLandsOn(1) }
    assertViewerIsOn(2)
  }

  @Test
  fun aSwipeBackStaysWhenItLandsBeforeTheAppTakesInTheSwipeOn() = viewerTest {
    onTold = { post -> if (post == 1) swipeLandsOn(0) }
    change { swipeLandsOn(1) }
    assertViewerIsOn(0)
  }

  @Test
  fun theEndPageStaysWhenItLandsAsTheAppTakesInTheLastPost() = viewerTest {
    onTakenIn = { post -> if (post == 4) swipeLandsOn(5) }
    change { swipeLandsOn(4) }
    assertViewerIsOn(post = 4, page = 5)
  }

  @Test
  fun openingAnotherPostShowsIt() = viewerTest {
    change { swipeLandsOn(1) }
    change {
      shown = 3
      openings++
    }
    assertViewerIsOn(3)
  }

  @Test
  fun aPostThatMovesInTheListIsFollowedAlsoToAPlaceSwipedFrom() = viewerTest {
    change { swipeLandsOn(1) }
    change { shown = 3 }
    assertViewerIsOn(3)
    change { shown = 1 }
    assertViewerIsOn(1)
  }

  @Test
  fun theEndPageTurnsIntoTheNextPostOnceMoreAreLoaded() = viewerTest {
    change { swipeLandsOn(4) }
    change { swipeLandsOn(5) }
    assertViewerIsOn(post = 4, page = 5)

    change { loaded = 8 }
    assertViewerIsOn(5)
  }

  @Test
  fun aSwipeBackFromTheEndPageReturnsToTheLastPost() = viewerTest {
    change { swipeLandsOn(4) }
    change { swipeLandsOn(5) }
    change { swipeLandsOn(4) }
    assertViewerIsOn(4)
  }

  @Test
  @Tag("heavy")
  fun openingAnotherPostWhileASwipeStillMovesShowsIt() = phoneViewerTest {
    showViewer(*ViewerPosts.gridful.take(5).toTypedArray())
    openToPeek()
    flickToTheNextPost()
    assertTrue(pagerMovesOverAFrame(), "the pager came to rest before the other post opened")

    openPost(3)
    frames(SETTLE_FRAMES)
    assertEquals(3, shownIndex)

    flickToTheNextPost()
    frames(SETTLE_FRAMES)
    assertEquals(4, shownIndex, "the post after the one opened")
  }

  private fun PhoneViewerScreen.flickToTheNextPost() {
    val finger = press(pictureAboveTheSheet())
    repeat(FLICK_MOVES) { finger.moveBy(Offset(-FLICK_STEP, 0f)) }
    finger.lift()
  }

  private companion object {
    const val FLICK_MOVES = 3
    const val FLICK_STEP = 60f
    const val SETTLE_FRAMES = 60
  }
}
