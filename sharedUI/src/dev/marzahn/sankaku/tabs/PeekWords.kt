package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.ui.Tip

data class PeekWords(val kind: String?, val title: String?) {
  companion object {
    internal val None = PeekWords(kind = null, title = null)

    internal fun onlyKind(tab: TabState) = PeekWords(kindLabel(tab, source = null), title = null)
  }
}

internal sealed interface OverPill {
  val barAtRest: BarSeen

  data class OfATip(val tip: Tip) : OverPill {
    override val barAtRest = BarSeen.OnlyPill
  }

  data class DoneWith(val source: LeavingBlock.Done) : OverPill {
    override val barAtRest = BarSeen.OnlyPill
  }

  data object Line : OverPill {
    override val barAtRest = BarSeen.PillAndLine
  }
}

enum class BarBackdrop { Page, Picture, ListedBook }

internal fun UpNextState.overPill(blockOffer: BlockOffer?, backdrop: BarBackdrop): OverPill {
  val tip = tips.current?.takeIf { it.isOverPill && backdrop == BarBackdrop.Page }
  if (tip != null) return OverPill.OfATip(tip)
  val source = if (backdrop == BarBackdrop.ListedBook) null else blockOffer?.sourceToOffer(this)
  return source?.let(OverPill::DoneWith) ?: OverPill.Line
}

internal enum class BarSeen { PillAndLine, OnlyPill, Nothing }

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
