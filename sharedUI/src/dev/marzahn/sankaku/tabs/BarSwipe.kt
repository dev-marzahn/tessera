package dev.marzahn.sankaku.tabs

import androidx.compose.ui.Modifier

enum class BarSwipe {
  MovesQueue,

  Held,

  LeftToThePage,
}

internal fun Modifier.barSwipe(swipe: BarSwipe, from: TabId): Modifier = when (swipe) {
  BarSwipe.MovesQueue, BarSwipe.Held ->
    queueSwipe(enabled = swipe == BarSwipe.MovesQueue, from = from, claimSideways = true)
  BarSwipe.LeftToThePage -> this
}
