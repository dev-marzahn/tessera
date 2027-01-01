package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.mutableStateListOf
import kotlin.uuid.Uuid

internal data class Jump(
  val to: TabId,
  val from: TabId,
  val moved: Boolean = false,
  val step: String = Uuid.random().toString(),
) {
  fun handedOnTo(landing: TabId) = Jump(landing, from, moved)

  fun saved() = SavedJump(to.value, from.value, moved, step)
}

internal fun SavedJump.restored() = Jump(TabId(to), TabId(from), moved, step ?: "$to|$from|$moved")

internal class JumpHistory {
  private val steps = mutableStateListOf<Jump>()

  fun remember(step: Jump) {
    if (step.to == step.from) return
    steps += step
    if (steps.size > MAX) steps.removeRange(0, steps.size - MAX)
  }

  fun <T : Any> newestInto(to: TabId, moves: Boolean, from: (TabId) -> T?): Pair<Jump, T>? =
    steps.asReversed().firstNotNullOfOrNull { jump ->
      if (jump.to != to || (jump.moved && !moves)) null else from(jump.from)?.let { jump to it }
    }

  fun withdraw(step: Jump) {
    val newest = steps.indexOfLast { it.step == step.step }
    if (newest >= 0) steps.removeAt(newest)
  }

  fun forgetInto(items: Collection<TabId>) {
    steps.removeAll { it.to in items }
  }

  fun renamed(ids: Map<TabId, TabId>) {
    steps.replaceAll { it.copy(to = ids[it.to] ?: it.to, from = ids[it.from] ?: it.from) }
  }

  fun clear() = steps.clear()

  fun saved(kept: (TabId) -> Boolean): List<SavedJump> = steps.filter { kept(it.to) && kept(it.from) }.map(Jump::saved)

  fun restore(saved: List<SavedJump>) {
    steps += saved.map { it.restored() }
  }

  companion object {
    const val MAX = 50
  }
}
