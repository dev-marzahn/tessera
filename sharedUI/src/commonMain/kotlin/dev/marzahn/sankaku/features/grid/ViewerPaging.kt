package dev.marzahn.sankaku.features.grid

import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.flow.first

@Composable
internal fun KeepPagerOnPost(
  pager: PagerState,
  index: Int,
  opening: ViewerOpening,
  loadedCount: Int,
  onPageChosen: (Int) -> Unit,
) {
  val composedIndex by rememberUpdatedState(index)
  val currentLoaded by rememberUpdatedState(loadedCount)
  val currentOnPageChosen by rememberUpdatedState(onPageChosen)
  LaunchedEffect(pager, opening) {
    var lastComposed = composedIndex
    var agreed = composedIndex
    if (pager.isScrollInProgress || pager.settledPage != agreed) {
      pager.requestScrollToPage(agreed)
      pager.awaitRest()
    }
    snapshotFlow {
      PagerPlace(pager.settledPage, pager.isScrollInProgress, composedIndex, currentLoaded)
    }.collect { place ->
      val appMovedOn = place.index != lastComposed && place.index != agreed
      lastComposed = place.index
      if (appMovedOn) {
        agreed = place.index
        if (!place.scrolling && place.page != agreed) pager.requestScrollToPage(agreed)
        pager.awaitRest()
      } else if (place.page != agreed && place.page < place.loaded) {
        agreed = place.page
        currentOnPageChosen(place.page)
      }
    }
  }
}

private data class PagerPlace(val page: Int, val scrolling: Boolean, val index: Int, val loaded: Int)

private suspend fun PagerState.awaitRest() {
  snapshotFlow { isScrollInProgress }.first { !it }
}

@Composable
internal fun rememberSwipePath(): SwipePath {
  val slop = LocalViewConfiguration.current.touchSlop
  val layoutDirection = LocalLayoutDirection.current
  return remember(slop, layoutDirection) { SwipePath(slop, layoutDirection) }
}

internal class SwipePath(private val slop: Float, layoutDirection: LayoutDirection) {
  private val towardsNextPage = if (layoutDirection == LayoutDirection.Ltr) -1f else 1f
  private var at = 0f
  private var lowest = 0f
  private var highest = 0f

  fun startAt(fingerX: Float) {
    at = fingerX * towardsNextPage
    lowest = at
    highest = at
  }

  fun moveTo(fingerX: Float) {
    at = fingerX * towardsNextPage
    lowest = minOf(lowest, at)
    highest = maxOf(highest, at)
  }

  fun possibleFling(pagerVelocity: Float): Float {
    val movedOn = at - lowest > slop
    val movedBack = highest - at > slop
    val againstTheSwipe = pagerVelocity > 0f && movedBack && !movedOn || pagerVelocity < 0f && movedOn && !movedBack
    return if (againstTheSwipe) 0f else pagerVelocity
  }
}

internal fun Modifier.trackSwipes(path: SwipePath): Modifier = pointerInput(path) {
  awaitEachGesture {
    var finger: PointerInputChange? = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    while (finger != null) finger = followUntilLifted(finger, path)
  }
}

private suspend fun AwaitPointerEventScope.followUntilLifted(
  down: PointerInputChange,
  path: SwipePath,
): PointerInputChange? {
  path.startAt(down.position.x)
  while (true) {
    val touches = awaitPointerEvent(PointerEventPass.Initial).changes
    val finger = touches.firstOrNull { it.id == down.id } ?: return null
    finger.historical.forEach { path.moveTo(it.position.x) }
    path.moveTo(finger.position.x)
    if (!finger.pressed) return touches.firstOrNull { it.pressed }
  }
}

@Composable
internal fun flingAlongSwipe(pager: PagerState, path: SwipePath): TargetedFlingBehavior {
  val snap = PagerDefaults.flingBehavior(pager)
  return remember(snap, path) {
    object : TargetedFlingBehavior {
      override suspend fun ScrollScope.performFling(
        initialVelocity: Float,
        onRemainingDistanceUpdated: (Float) -> Unit,
      ): Float = with(snap) { performFling(path.possibleFling(initialVelocity), onRemainingDistanceUpdated) }
    }
  }
}
