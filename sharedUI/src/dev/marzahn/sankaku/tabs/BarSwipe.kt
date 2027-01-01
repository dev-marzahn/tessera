package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier

enum class BarSwipe {
  MovesQueue,

  Held,

  LeftToThePage,
}

@Composable
internal fun ShellBarSwipe(state: QueueSwipeState?, findsShown: Boolean, bar: @Composable (BarSwipe) -> Unit) {
  CompositionLocalProvider(LocalQueueSwipe provides state) {
    bar(if (findsShown) BarSwipe.Held else BarSwipe.MovesQueue)
  }
}

internal fun Modifier.barSwipe(swipe: BarSwipe, from: TabId): Modifier = when (swipe) {
  BarSwipe.MovesQueue, BarSwipe.Held ->
    queueSwipe(enabled = swipe == BarSwipe.MovesQueue, from = from, claimSideways = true)
  BarSwipe.LeftToThePage -> this
}
