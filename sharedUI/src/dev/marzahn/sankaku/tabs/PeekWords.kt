package dev.marzahn.sankaku.tabs

data class PeekWords(val kind: String?, val title: String?) {
  companion object {
    internal val EmptyCard = PeekWords(kind = null, title = null)

    internal fun onlyKind(tab: TabState) = PeekWords(kindLabel(tab, source = null), title = null)
  }
}

internal enum class BarSeen { PillAndLine, OnlyPill, Nothing }

internal class SaidByBar(
  private val names: Set<String> = emptySet(),
  private val isNextNamed: Boolean = false,
  private val itemInPill: TabId? = null,
) {
  fun peekOn(tab: TabState, source: TabState?): PeekWords =
    if (isNextNamed) PeekWords.onlyKind(tab) else peekBack(tab, source)

  fun peekBack(tab: TabState, source: TabState?): PeekWords =
    if (tab.id == itemInPill) {
      PeekWords.onlyKind(tab)
    } else {
      PeekWords(kindLabel(tab, source?.takeUnless { it.title in names }), tab.title.takeUnless { it in names })
    }

  fun cardPeek(title: String): PeekWords = if (isNextNamed) PeekWords.EmptyCard else PeekWords(kind = null, title)
}
