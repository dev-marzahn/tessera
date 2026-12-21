package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.Feed
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.queue.SourceKey

internal class UnviewedKept(
  private val keptItems: List<TabState>,
  private val keptRoutes: List<Route?>,
  private val indexById: Map<String, Int>,
  private val keptIndexByTabIndex: IntArray,
) {
  private var seenStore: SeenStore? = null
  private var seenSize: Int = -1
  private var seenRevision: Int = -1
  private var firstIndex: Int = 0

  fun onReset(tab: TabState) {
    val tabIndex = indexById[tab.id.value] ?: return
    val index = keptIndexByTabIndex[tabIndex]
    if (index in 0 until firstIndex) firstIndex = index
  }

  fun carryFrom(previous: UnviewedKept) {
    val store = previous.seenStore ?: return
    val limit = minOf(previous.firstIndex, keptItems.size)
    var prefix = 0
    while (
      prefix < limit &&
      keptItems[prefix] === previous.keptItems[prefix] &&
      keptRoutes[prefix] == previous.keptRoutes[prefix]
    ) {
      prefix++
    }
    seenStore = store
    seenSize = previous.seenSize
    seenRevision = previous.seenRevision
    firstIndex = prefix
  }

  fun firstIndex(seen: SeenStore): Int {
    val revision = seen.revision.value
    val size = seen.size
    val grewOnly = seenStore === seen && revision >= seenRevision && size - seenSize == revision - seenRevision
    if (!grewOnly) {
      seenStore = seen
      firstIndex = 0
    }
    seenSize = size
    seenRevision = revision
    while (firstIndex < keptItems.size && keptItems[firstIndex].viewedSinceKept(seen)) {
      firstIndex++
    }
    return firstIndex
  }

  fun hasAny(seen: SeenStore): Boolean = firstIndex(seen) < keptItems.size
}

internal class QueueIndex(val tabs: List<TabState>, val version: Int = 0) {
  private class KeptBlock(
    val members: List<TabState>,
    initialLater: Int,
  ) {
    var laterCount by mutableIntStateOf(initialLater)
  }

  private val indexById = HashMap<String, Int>(tabs.size * 2)
  private val countedPrefix = IntArray(tabs.size + 1)
  private val sources = HashMap<SourceKey, Int>()
  private val feeds = HashMap<Feed, Int>()
  private val childrenCountByBlock = HashMap<TabId, Int>()
  private val keptByBlock = HashMap<TabId, KeptBlock>()
  private val keptPositionByIndex = IntArray(tabs.size)
  private val blockEndByIndex = IntArray(tabs.size)
  private val contiguousByIndex = arrayOfNulls<ContiguousBlock>(tabs.size)
  private val headBlocks = HashMap<TabId, QueueBlock>()
  private val keptItems = ArrayList<TabState>()
  private val keptRoutes = ArrayList<Route?>()
  private val keptIndexByTabIndex = IntArray(tabs.size) { -1 }

  val unviewed = UnviewedKept(keptItems, keptRoutes, indexById, keptIndexByTabIndex)

  val countedItems: Int get() = countedPrefix[tabs.size]

  val keptTabs: List<TabState> get() = keptItems

  val queuePositions: (Route) -> Int? = { route ->
    val feedIndex = (route as? Route.Grid)?.let { QueueKind.feedOf(it.tags) }?.let(feeds::get)
    val found = feedIndex ?: sourceKeyOf(route)?.let(sources::get)
    found?.let { countedPosition(it).coerceAtLeast(1) }
  }

  init {
    val keptLists = HashMap<TabId, MutableList<TabState>>()
    val laterCounts = HashMap<TabId, Int>()
    for (i in tabs.indices) {
      val tab = tabs[i]
      val top = tab.top
      val kind = queueKind(top)
      indexById[tab.id.value] = i
      countedPrefix[i + 1] = countedPrefix[i] + if (kind != QueueKind.Feed) 1 else 0
      tab.sourceKey?.let { sources.putIfAbsent(it, i) }
      if (top is Route.Grid && kind == QueueKind.Feed) {
        QueueKind.feedOf(top.tags)?.let { feeds.putIfAbsent(it, i) }
      }
      val block = tab.block
      if (block != null && block != tab.id) {
        childrenCountByBlock[block] = (childrenCountByBlock[block] ?: 0) + 1
      }
      if (kind.isKept) {
        keptIndexByTabIndex[i] = keptItems.size
        keptItems += tab
        keptRoutes += top
        if (block != null) {
          val list = keptLists.getOrPut(block) { ArrayList() }
          list += tab
          keptPositionByIndex[i] = list.size
          if (tab.isLaterFor(top)) laterCounts[block] = (laterCounts[block] ?: 0) + 1
        }
      }
    }
    keptLists.forEach { (head, members) ->
      keptByBlock[head] = KeptBlock(members, laterCounts[head] ?: 0)
    }
    if (tabs.isNotEmpty()) {
      blockEndByIndex[tabs.lastIndex] = tabs.lastIndex
      for (i in tabs.lastIndex - 1 downTo 0) {
        blockEndByIndex[i] = if (tabs[i + 1].block == tabs[i].head) blockEndByIndex[i + 1] else i
      }
    }
    for (block in queueBlocks(tabs)) {
      val info = ContiguousBlock(block.head, block.kept.any { tabs[it].kind.isKept })
      block.headIndex?.let { headIdx ->
        contiguousByIndex[headIdx] = info
        headBlocks.putIfAbsent(block.head, block)
      }
      for (keptIdx in block.kept) {
        contiguousByIndex[keptIdx] = info
      }
    }
  }

  fun indexOf(id: TabId): Int = indexById[id.value] ?: -1

  fun sourceFor(key: SourceKey): TabState? = sources[key]?.let(tabs::get)

  fun feedFor(feed: Feed): TabState? = feeds[feed]?.let(tabs::get)

  fun countedPosition(index: Int): Int = countedPrefix[(index + 1).coerceIn(0, tabs.size)]

  fun blockEnd(index: Int): Int = blockEndByIndex[index]

  fun keptPostsOf(head: TabId): Int = childrenCountByBlock[head] ?: 0

  fun firstKeptInBlock(head: TabId): TabState? = keptByBlock[head]?.members?.firstOrNull()

  fun contiguousBlockOf(id: TabId): ContiguousBlock? = indexById[id.value]?.let { contiguousByIndex[it] }

  fun onLaterChanged(tab: TabState, later: Boolean) {
    val block = tab.block?.let(keptByBlock::get) ?: return
    if (indexById[tab.id.value]?.let { keptPositionByIndex[it] > 0 } == true) {
      block.laterCount = (block.laterCount + if (later) 1 else -1).coerceIn(0, block.members.size)
    }
  }

  fun placeAt(index: Int, dropped: (TabId) -> Int): BlockPlace? {
    val tab = tabs.getOrNull(index) ?: return null
    return if (tab.kind.isKept) {
      val head = tab.block
      val block = head?.let(keptByBlock::get)
      val position = keptPositionByIndex[index]
      if (head != null && block != null && position > 0) {
        val droppedCount = dropped(head)
        val decisions = KeptProgress(block.laterCount + droppedCount, block.members.size + droppedCount)
        keptBlockPlace(tab, tabOf(head), position, block.members.size, decisions)
      } else {
        null
      }
    } else {
      val kept = keptByBlock[tab.id]?.members?.size ?: 0
      if (headsKeptPosts(tab.kind) && kept > 0) BlockPlace.Head(tab.title, kept, tab.shortTitle) else null
    }
  }

  internal fun keptBlock(head: TabId): Pair<TabState, List<Int>>? = headBlocks[head]?.let { block ->
    block.headIndex?.let(tabs::get)?.takeIf { it.kind == QueueKind.Source }?.let { it to block.kept }
  }
}

internal class ContiguousBlock(val head: TabId, val hasKept: Boolean)

internal fun QueueIndex.tabOf(id: TabId): TabState? = indexOf(id).takeIf { it >= 0 }?.let(tabs::get)

internal fun QueueIndex.sourceOf(tab: TabState): TabState? =
  tab.takeIf { it.kind.isKept }?.block?.let(::tabOf)?.takeIf { headsKeptPosts(it.kind) }

internal fun QueueIndex.leavingBlockDone(left: TabId, seen: (TabState) -> Boolean): LeavingBlock.Done? {
  val (head, kept) = keptBlock(left) ?: return null
  var count = 0
  var allSeen = true
  for (i in kept) {
    val tab = tabs[i]
    if (tab.kind.isKept) {
      if (!seen(tab)) {
        allSeen = false
        break
      }
      count++
    }
  }
  return if (allSeen) LeavingBlock.Done(head.id, head.title, count) else null
}
