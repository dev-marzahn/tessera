package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.queue.QueueKind
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class BlockShown {
  var head: TabId? = null
    private set

  var hadKept: Boolean = false
    private set

  fun moveTo(block: ContiguousBlock?) {
    hadKept = block?.hasKept == true || (block?.head == head && hadKept)
    head = block?.head
  }
}

internal class SourcesLeft(private val walkOn: CoroutineDispatcher = Dispatchers.Default) {
  private val shown = BlockShown()
  private var unasked = emptyList<TabId>()

  fun blockLeftFor(block: ContiguousBlock?): TabId? {
    val left = shown.head.takeIf { shown.hadKept && it != block?.head }
    shown.moveTo(block)
    return left
  }

  suspend fun doneOnLeaving(left: TabId?, controller: TabsController, offered: Set<TabId>): LeavingBlock.Done? {
    val queueIndex = controller.queueIndex()
    val here = queueIndex.tabOf(controller.active.value)?.head
    unasked = (unasked.filter { it != left } + listOfNotNull(left))
      .filter { it !in offered && queueIndex.tabOf(it)?.kind == QueueKind.Source }
    val elsewhere = unasked.filterTo(LinkedHashSet()) { it != here }
    val done = elsewhere - aheadAmong(elsewhere, controller.moves)
    val indexAfterWalk = controller.queueIndex()
    val asked = done.mapNotNull(indexAfterWalk::tabOf).lastOrNull() ?: return null
    unasked = unasked - (done - asked.id)
    return LeavingBlock.Done(asked.id, asked.title, seen = 0)
  }

  private suspend fun aheadAmong(heads: Set<TabId>, moves: QueueMoves): Set<TabId> {
    val now = (if (heads.isEmpty()) null else moves.pathNow) ?: return emptySet()
    return withContext(walkOn) {
      now.blocksAhead().filter { it in heads }.distinct().take(heads.size).toSet()
    }
  }
}

internal suspend fun BlockOffer.askAfterMove(controller: TabsController, isQuiet: Boolean) {
  val item = controller.active.value
  val left = sourcesLeft.blockLeftFor(controller.queueIndex().contiguousBlockOf(item))
  if (isQuiet || controller.clearedTo == item) return
  sourcesLeft.doneOnLeaving(left, controller, offered)?.let(::show)
}
