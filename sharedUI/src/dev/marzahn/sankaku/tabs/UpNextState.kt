package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.ui.Tip
import dev.marzahn.sankaku.ui.Tips
import kotlinx.coroutines.flow.StateFlow

sealed interface UpNextCard {
  sealed interface AtEnd : UpNextCard

  data object End : AtEnd

  data object KeptEnd : AtEnd

  data class Found(val offer: BlockFinds.Offer) : UpNextCard
}

data class Behind(val item: TabState, private val isCovered: Boolean) {
  val action: String get() = if (isCovered) backToLabel(item.title) else PREVIOUS_ITEM

  val label: String get() = if (isCovered) action else "$action: ${item.title}"
}

sealed interface Ahead {
  val title: String?

  fun closePane(hasPrevious: Boolean): Pane? = when (this) {
    Sort -> Sort
    is End -> takeIf { hasPrevious }
    is Item, Ahead.Nothing -> null
  }

  sealed interface Item : Ahead {
    val item: TabState

    override val title: String get() = item.title
  }

  data class Next(override val item: TabState) : Item

  data class Covered(override val item: TabState) : Item

  sealed interface Pane : Ahead {
    override val title: String

    val label: String
  }

  data object Sort : Pane {
    override val title: String = SORT

    override val label: String = nextLine(SORT)
  }

  data class End(override val title: String) : Pane {
    override val label: String get() = title
  }

  data object Nothing : Ahead {
    override val title: String? = null
  }
}

sealed interface RunOrigin {
  data object QueuePage : RunOrigin

  data class EndCard(val over: TabId) : RunOrigin

  data object Item : RunOrigin

  fun land(onQueuePage: () -> Unit, onContent: () -> Unit = {}) {
    if (this == QueuePage) onQueuePage() else onContent()
  }
}

class UpNextState(
  internal val tabs: TabsController,
  private val privacy: PrivacySettings,
  private val deck: SortDeck,
  private val tips: Tips,
  internal val finds: BlockFinds,
) {
  private var shown: Shown? by mutableStateOf(null)

  val endCard: UpNextCard.AtEnd? get() = shown?.card

  val card: UpNextCard? get() = endCard ?: finds.offer?.let(UpNextCard::Found)

  val gOnly: StateFlow<Boolean> get() = privacy.gOnly

  val sortGoneInto: TabId? get() = deck.goneIn

  internal val isTipOverPill: Boolean get() = tips.current?.isOverPill == true

  fun ahead(): Ahead = when (card) {
    is UpNextCard.AtEnd -> Ahead.Nothing
    is UpNextCard.Found -> Ahead.Covered(tabs.activeTab)
    null -> aheadOfItem()
  }

  private fun aheadOfItem(): Ahead {
    val next = tabs.neighbour(forward = true)
    return when {
      deck.isNext() -> Ahead.Sort
      next != null -> Ahead.Next(next)
      else -> Ahead.End(endName())
    }
  }

  fun behind(): Behind? = if (endCard != null) {
    Behind(tabs.activeTab, isCovered = true)
  } else {
    tabs.neighbour(forward = false)?.let { Behind(it, isCovered = false) }
  }

  fun showsLaterHint(onKeptPost: Boolean): Boolean = onKeptPost && tips.pending(Tip.LaterHint) && card == null

  fun forward(): Boolean {
    if (showsLaterHint(onKeptPost = tabs.activeTab.kind.isKept)) tips.used(Tip.LaterHint)
    return moveOn()
  }

  fun back(): Boolean {
    if (endCard != null) {
      dismiss()
      return false
    }
    finds.notNow()
    return tabs.previous()
  }

  fun cycle(forward: Boolean) {
    when {
      forward && endCard != null -> {
        dismiss()
        tabs.wrapToFirst()
      }
      forward -> moveOn()
      card == null -> tabs.previousOrWrapToLast()
      else -> back()
    }
  }

  fun leaveCard() {
    when {
      card != UpNextCard.KeptEnd -> dismiss()
      tabs.runEndCard() != null -> backToRunOrigin()
      else -> endKept()
    }
  }

  fun closeActive() {
    if (card != null) dismiss() else tabs.close(tabs.active.value)
  }

  private fun moveOn(): Boolean = when (ahead()) {
    is Ahead.Next -> {
      dismiss()
      tabs.next()
    }
    is Ahead.Covered -> {
      dismiss()
      false
    }
    Ahead.Sort -> {
      dismiss()
      tabs.movedOn()
      backToSort()
      false
    }
    is Ahead.End -> {
      tabs.movedOn()
      showEnd()
      false
    }
    Ahead.Nothing -> false
  }

  fun backToSort() {
    deck.backToDeck()
  }

  fun closeGoneIn() {
    deck.closeAndNext()
  }

  fun backToStart() {
    dismiss()
    tabs.backToStart(privacy.gOnly.value)
  }

  fun browse() {
    dismiss()
    tabs.showBrowse()
  }

  fun goThroughKeptFromEndCard(posts: List<TabState>, at: TabState) {
    if (posts.isEmpty()) return
    val over = endCardOver()
    dismiss()
    tabs.startKeptRun(posts.map { it.id }, at.id, endCard = over)
  }

  fun goThroughLaterFromEndCard(ids: List<TabId>) {
    val over = endCardOver()
    dismiss()
    tabs.startLaterRun(ids, endCard = over)
  }

  private fun endCardOver(): TabId? = shown?.takeIf { it.card == UpNextCard.End }?.id

  fun backToRunOrigin(): RunOrigin = returnToEndCard(tabs.runEndCard(), tabs::endKeptRun)

  fun endSort(back: Boolean): RunOrigin {
    val finds = deck.goesOnTo != null
    val origin = returnToEndCard(if (back) deck.runEndCard() else null, deck::end)
    return if (finds) RunOrigin.Item else origin
  }

  private fun returnToEndCard(over: TabId?, endRun: () -> Unit): RunOrigin {
    endRun()
    if (over == null) return RunOrigin.QueuePage
    tabs.activate(over)
    show(UpNextCard.End)
    return RunOrigin.EndCard(over)
  }

  fun endAtStart() {
    leaveEnd()
    finds.notNow()
  }

  fun sort() {
    val over = endCardOver()
    dismiss()
    deck.start(endCard = over)
  }

  fun showAhead(pane: Ahead.Pane) {
    when (pane) {
      is Ahead.End -> showEnd()
      Ahead.Sort -> backToSort()
    }
  }

  fun itemShown(id: TabId, top: Route?) {
    if (shown?.landedOn(id, top) != true) leaveEnd()
    finds.itemShown(id)
  }

  fun dismiss() {
    if (endCard == null) finds.notNow()
    leaveEnd()
  }

  private fun leaveEnd() {
    shown = null
    if (tabs.keptRunOver()) tabs.endKeptRun()
  }

  fun endName(): String = keptTally()?.kind?.endPane ?: END_PANE

  internal val endTitle: String get() = if (sortGoneInto != null) SORT else endName()

  fun keptTally(): KeptTally? = tabs.keptTally()

  fun endKept() {
    dismiss()
    tabs.endKeptRun()
  }

  fun goThroughLater(ids: List<TabId>) {
    dismiss()
    tabs.startLaterRun(ids)
  }

  fun showKeptEnd() = show(UpNextCard.KeptEnd)

  private fun showEnd() = show(if (keptTally() != null) UpNextCard.KeptEnd else UpNextCard.End)

  private fun show(card: UpNextCard.AtEnd) {
    shown = tabs.activeTab.let { Shown(card, it.id, it.top) }
  }

  private class Shown(val card: UpNextCard.AtEnd, val id: TabId, val top: Route?) {
    fun landedOn(id: TabId, top: Route?): Boolean = this.id == id && this.top == top
  }
}

internal fun shownSearch(endCard: UpNextCard.AtEnd?, top: Route?): Route? =
  if (endCard == null) top else Route.Grid(emptyList())
