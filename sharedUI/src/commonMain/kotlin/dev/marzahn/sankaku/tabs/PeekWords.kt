package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.queue.QueueKind

data class PeekWords(val kind: String?, val title: String?, val leaving: String? = null) {
  companion object {
    internal val EmptyCard = PeekWords(kind = null, title = null)

    internal fun onlyKind(tab: TabState) = PeekWords(kindLabel(tab, source = null), title = null)

    internal fun of(tab: TabState, source: TabState?, said: Set<String> = emptySet(), leaving: String? = null) =
      PeekWords(
        kind = kindLabel(tab, source?.takeUnless { it.title in said }),
        title = tab.title.takeUnless { it in said },
        leaving = leaving,
      )
  }
}

internal fun kindLabel(tab: TabState, source: TabState?): String = when (tab.kind) {
  QueueKind.KeptPost -> source?.let { "Kept · from ${it.title}" } ?: "Kept post"
  QueueKind.KeptBook -> source?.let { "Kept book · from ${it.title}" } ?: "Kept book"
  QueueKind.Source -> "Source"
  QueueKind.Feed -> "Feed"
  QueueKind.Other -> "Queue item"
}
