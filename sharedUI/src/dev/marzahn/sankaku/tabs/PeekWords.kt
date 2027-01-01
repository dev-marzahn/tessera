package dev.marzahn.sankaku.tabs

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
