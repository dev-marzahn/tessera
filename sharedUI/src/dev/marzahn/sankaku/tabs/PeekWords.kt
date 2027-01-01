package dev.marzahn.sankaku.tabs

data class PeekWords(val kind: String?, val title: String?) {
  companion object {
    internal val None = PeekWords(kind = null, title = null)

    internal fun onlyKind(tab: TabState) = PeekWords(kindLabel(tab, source = null), title = null)
  }
}

internal enum class BarSeen { PillAndLine, OnlyPill, Nothing }

internal fun UpNextState.barAtRest(blockOffer: BlockOffer?): BarSeen =
  if (isTipOverPill || blockOffer?.titleOverPill(this) != null) BarSeen.OnlyPill else BarSeen.PillAndLine

internal fun UpNextState.saidByBar(seen: BarSeen, findWords: FindWords?): SaidByBar = when (val card = card) {
  is UpNextCard.Found -> SaidByBar(tabs, names = setOf(card.offer.name), isNextNamed = true)
  is UpNextCard.AtEnd -> SaidByBar(tabs)
  null -> checkNotNull(findWords) { "The queue on a phone shows an item without a path" }.said(seen)
}

internal class SaidByBar(
  private val tabs: TabsController,
  private val names: Set<String> = emptySet(),
  private val isNextNamed: Boolean = false,
  private val itemInPill: TabId? = null,
) {
  fun peekOn(ahead: Ahead): PeekWords = when (ahead) {
    is Ahead.Item -> if (isNextNamed) PeekWords.onlyKind(ahead.item) else peekBack(ahead.item)
    is Ahead.Pane -> if (isNextNamed) PeekWords.None else PeekWords(kind = null, ahead.title)
    Ahead.Nothing -> PeekWords.None
  }

  fun peekBack(tab: TabState): PeekWords {
    if (tab.id == itemInPill) return PeekWords.onlyKind(tab)
    val source = tabs.sourceOf(tab)?.takeUnless { it.title in names }
    return PeekWords(kindLabel(tab, source), tab.title.takeUnless { it in names })
  }
}
