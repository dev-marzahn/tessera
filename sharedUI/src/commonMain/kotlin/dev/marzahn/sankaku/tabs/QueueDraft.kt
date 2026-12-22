package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.queue.SourceKey

internal class QueueDraft(queue: List<TabState>) {
  private val draft = mutableListOf<TabState>()
  private val openByKey = HashMap<SourceKey, MutableList<TabState>>()
  private val leftByClosedSearch: Map<HeadSearch?, List<TabState>> = queue.groupBy(::closedHeadSearch)

  init {
    insert(0, queue)
  }

  val tabs: List<TabState> get() = draft.toList()

  fun sourceFor(key: SourceKey): TabState? = openByKey[key]?.minByOrNull(draft::indexOf)

  fun addToBlockOf(source: TabState, kept: List<TabState>) {
    insert(blockEnd(draft, draft.indexOf(source)) + 1, kept)
  }

  fun addSource(source: TabState, kept: List<TabState>) {
    val left = headSearch(source.top)?.let(leftByClosedSearch::get)?.firstOrNull { it.closedSource != null }
    val at = left?.let(draft::indexOf) ?: draft.size
    if (left != null) blockFrom(draft, at).forEach { it.joinBlockOf(source) }
    insert(at, listOf(source) + kept)
  }

  private fun insert(at: Int, added: List<TabState>) {
    draft.addAll(at, added)
    added.forEach { tab -> tab.sourceKey?.let { openByKey.getOrPut(it, ::mutableListOf) += tab } }
  }
}
