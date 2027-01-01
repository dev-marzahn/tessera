package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.isBooks
import dev.marzahn.sankaku.isLone

internal class StepsBack(
  private val jumps: JumpHistory,
  private val queue: () -> List<TabState>,
  private val openerOf: (TabState) -> TabState?,
  private val inKeptRun: (TabId) -> Boolean,
  private val showBack: (TabState) -> Unit,
) {
  fun jumpedFrom(tab: TabState, moves: Boolean): TabState? = newestJump(tab, moves)?.second

  fun returnOf(tab: TabState, moves: Boolean): TabState? = jumpedFrom(tab, moves) ?: usedSourceOpener(tab)

  fun backFromJump(tab: TabState, moves: Boolean): Boolean {
    val (jump, from) = newestJump(tab, moves) ?: return false
    jumps.withdraw(jump)
    showBack(from)
    return true
  }

  fun backReturn(tab: TabState, moves: Boolean): Boolean {
    if (backFromJump(tab, moves)) return true
    val opener = usedSourceOpener(tab) ?: return false
    tab.openedFrom = null
    showBack(opener)
    return true
  }

  fun withdrawStepBack(from: TabState, to: TabState, moves: Boolean) {
    newestJump(from, moves)?.takeIf { it.second === to }?.let { jumps.withdraw(it.first) }
  }

  fun handedOver(shown: TabState, landing: TabState?, gone: Set<TabId>): Jump? {
    if (landing == null || inKeptRun(shown.id) || inKeptRun(landing.id)) return null
    val step = newestJump(shown, moves = true)
      ?.first
      ?.takeIf { it.from !in gone && it.from != landing.id }
      ?: return null
    return step.handedOnTo(landing.id)
  }

  fun openedFromItem(tab: TabState): TabState? {
    val from = tab.openedFrom ?: return null
    return queue().firstOrNull { it.id == from && it !== tab }
  }

  private fun newestJump(tab: TabState, moves: Boolean): Pair<Jump, TabState>? {
    if (tab.backStackSize != 1) return null
    val all = queue()
    return jumps.newestInto(tab.id, moves) { from -> all.firstOrNull { it.id == from && it !== tab } }
  }

  private fun usedSourceOpener(tab: TabState): TabState? {
    if (!tab.aloneInItsTab(posts = false) || openerOf(tab) != null) return null
    return openedFromItem(tab)
  }
}

internal fun TabState.aloneInItsTab(posts: Boolean): Boolean {
  val top = top
  return backStackSize == 1 && (top is Route.Grid || top?.isBooks == true || (posts && top?.isLone == true))
}
