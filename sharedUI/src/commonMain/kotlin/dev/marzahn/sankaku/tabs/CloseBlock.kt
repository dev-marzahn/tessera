package dev.marzahn.sankaku.tabs

internal fun TabsController.closeBlock(id: TabId): Pair<ClosedTab, String>? {
  val all = tabs.value
  val head = blockHeadOf(all, id) ?: id
  val ids = blockIds(all, head)
  val title = all.firstOrNull { it.id == head }?.title
    ?: all.firstOrNull { it.id in ids }?.let { kept -> kept.closedSource?.let { closedSourceName(it, kept.tagNames) } }
    ?: return null
  return closeAll(ids)?.let { it to title }
}
