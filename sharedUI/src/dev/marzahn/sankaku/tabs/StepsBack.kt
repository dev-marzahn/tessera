package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.isBooks
import dev.marzahn.sankaku.isLone

internal class StepsBack(
  private val jumps: JumpHistory,
  private val queue: OpenQueue,
  private val isJustOpened: (TabState) -> Boolean,
) {
  fun returnStep(tab: TabState): Step? = jumpStep(tab) ?: usedSourceReturnStep(tab)

  private fun jumpStep(tab: TabState): Step? =
    newestJump(tab)?.let { (jump, from) -> Step(from, Arrival.Returned) { jumps.withdraw(jump) } }

  private fun usedSourceReturnStep(tab: TabState): Step? {
    if (!tab.aloneInItsTab(posts = false) || isJustOpened(tab)) return null
    return queue.openerOf(tab)?.let { Step(it, Arrival.Returned) { tab.openedFrom = null } }
  }

  fun jumped(from: TabId, to: TabId) = jumps.remember(Jump(to, from))

  fun moved(from: TabState, to: TabState, run: KeptRun?) {
    val leavesRunPost = from.id == run?.current
    val landsOnRunPost = run != null && to.id == run.shown(to, from.id).current
    if (leavesRunPost || landsOnRunPost) {
      jumps.forgetInto(listOfNotNull(from.id.takeIf { leavesRunPost }, to.id))
    } else {
      jumps.remember(Jump(to.id, from.id, moved = true))
    }
  }

  fun withdrawStepBack(from: TabState, to: TabState) {
    newestJump(from)?.takeIf { it.second === to }?.let { jumps.withdraw(it.first) }
  }

  fun handedOver(shown: TabState, landing: TabState, gone: Set<TabId>, run: KeptRun?): Jump? {
    if (run != null && (shown.id in run || landing.id in run)) return null
    val step = newestJump(shown)?.first?.takeIf { it.from !in gone && it.from != landing.id }
    return step?.handedOnTo(landing.id)
  }

  private fun newestJump(tab: TabState): Pair<Jump, TabState>? {
    if (tab.backStackSize != 1) return null
    return jumps.newestInto(tab.id) { from -> queue.index.tabOf(from)?.takeIf { it !== tab } }
  }
}

internal fun TabState.aloneInItsTab(posts: Boolean): Boolean {
  val top = top
  return backStackSize == 1 && (top is Route.Grid || top?.isBooks == true || (posts && top?.isLone == true))
}
