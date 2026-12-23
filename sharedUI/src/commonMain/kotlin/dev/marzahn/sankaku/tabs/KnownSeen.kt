package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.marzahn.sankaku.queue.SeenStore

@Composable
internal fun onceKnown(seen: SeenStore?): SeenStore? = seen?.takeIf { it.known.collectAsStateWithLifecycle().value }

@Composable
internal fun rememberSeenSinceKept(seen: SeenStore?): ((TabState) -> Boolean)? {
  val history = onceKnown(seen)
  val revision = history?.revision?.collectAsStateWithLifecycle()?.value
  return remember(history, revision) { history?.let { { tab: TabState -> tab.seenSinceKept(it) } } }
}
