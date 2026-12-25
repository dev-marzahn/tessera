package dev.marzahn.sankaku.features.grid

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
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
