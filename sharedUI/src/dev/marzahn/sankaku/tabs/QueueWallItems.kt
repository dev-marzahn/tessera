package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.api.dto.TagType
import dev.marzahn.sankaku.data.PostType
import dev.marzahn.sankaku.features.grid.Rating
import dev.marzahn.sankaku.features.post.postTypeName
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.queue.SeenStore

internal class WallBlock(val divider: WallDivider, val tiles: List<WallItem>)

internal sealed interface WallItem {
  val tab: TabState
  val key: String
  val spoken: String
  val current: Boolean
}

internal class WallDivider(
  val key: String,
  val title: String,
  val counts: List<String>,
  val source: WallSource? = null,
)

internal class WallSource(
  val tab: TabState,
  val tagType: TagType?,
  val isNew: Boolean,
  val current: Boolean,
  val progress: Float?,
)

internal enum class WallMark { None, Later, Seen }

internal class WallTile(
  private val row: QueueRow.Item,
  val type: PostType?,
  private val rating: Rating?,
  val mark: WallMark,
  override val current: Boolean,
  private val next: String? = null,
) : WallItem {
  override val tab: TabState get() = row.tab
  val adult: Boolean get() = row.adult
  override val key: String get() = tab.id.value

  override val spoken: String
    get() {
      val subtitle = queueRowSubtitle(tab, current, seen = mark == WallMark.Seen, rating, row.from, next)
      return listOfNotNull(tab.title, type?.let(::postTypeName), subtitle.spoken).joinToString(", ")
    }
}

internal class WayBack(val tab: TabState, post: TabPost?) {
  private val preview = tab.preview?.thumbs?.firstOrNull()
  val picture = lonePicture(tab.top) ?: preview?.image
  val adult = preview?.isAdult ?: isAdult(tab, post)
}

internal class WallFacts(
  val current: TabId,
  val known: Map<String, TabPost>,
  val seen: SeenStore?,
  val size: (TabState) -> SourceSize?,
  val tagType: (String) -> TagType?,
)

internal fun queueWall(
  listing: QueueListing,
  filter: QueueFilter,
  facts: WallFacts,
  finds: WallFinds? = null,
): List<WallBlock> {
  val listed = listing.postsOf(filter)?.mapTo(LinkedHashSet()) { it.id }
  val counted = { items: List<WallItem> -> filter.counted(items.count { it.isIn(listed) }) }
  val blocks = mutableListOf<WallDraft>()
  for (row in listing.rows) {
    when (row) {
      is QueueRow.ClosedBlock -> blocks += WallDraft { closedDivider(row, counted(it)) }
      is QueueRow.Item -> if (row.tab.kind.isKept) {
        val joinsLast = if (row.indented) blocks.isNotEmpty() else blocks.lastOrNull()?.sourceless == true
        if (!joinsLast) blocks += WallDraft(sourceless = true) { noSourceDivider(it, counted(it)) }
        blocks.last().tiles += facts.tile(row)
      } else {
        blocks += WallDraft(source = row.tab.id) { facts.sourceDivider(row.tab, counted(it)) }
      }
      is QueueRow.Inline, is QueueRow.HiddenByGOnly -> Unit
    }
  }
  return finds?.putInto(blocks, listed, facts) ?: blocks.map { it.finished(it.tiles) }
}

internal class WallDraft(
  val source: TabId? = null,
  val sourceless: Boolean = false,
  private val divider: (List<WallItem>) -> WallDivider,
) {
  val tiles = mutableListOf<WallTile>()

  fun finished(items: List<WallItem>, isAFind: Boolean = false): WallBlock {
    val divider = divider(items)
    return WallBlock(if (isAFind) WallDivider(divider.key, divider.title, divider.counts) else divider, items)
  }
}

private fun WallItem.isIn(listed: Set<TabId>?): Boolean = tab.kind.isKept && (listed == null || tab.id in listed)

private fun QueueFilter.counted(posts: Int): String? {
  val word = when (this) {
    QueueFilter.All, QueueFilter.Kept -> "kept"
    QueueFilter.Unseen -> "unseen"
    QueueFilter.Later -> "later"
  }
  return if (posts == 0) null else "${grouped(posts)} $word"
}

private fun closedDivider(row: QueueRow.ClosedBlock, kept: String?) =
  WallDivider("closed-${row.head.value}", row.source, listOfNotNull(kept))

private fun noSourceDivider(items: List<WallItem>, kept: String?) =
  WallDivider("no-source-${items.first().key}", "No source", listOfNotNull(kept))

private fun WallFacts.sourceDivider(tab: TabState, kept: String?): WallDivider {
  val isCurrent = tab.id == current
  val progress = tab.progressIn(size(tab))
  return WallDivider(
    key = tab.id.value,
    title = tab.title,
    counts = listOfNotNull(YOURE_HERE.takeIf { isCurrent }, kept, placeWords(tab, progress)),
    source = WallSource(
      tab,
      tagType = tab.oneTagKey()?.let(tagType),
      isNew = isNewSource(tab),
      current = isCurrent,
      progress = progressFraction(progress),
    ),
  )
}

private fun placeWords(tab: TabState, progress: SourceProgress): String? {
  if (tab.kind == QueueKind.Feed) return "Feed"
  return progress.positionInSize()
    ?: "place kept".takeIf { tab.place != null }
    ?: progress.size?.let { sizeWords(it, alone = it is SourceSize.Counted) }
}

internal fun WallFacts.tile(row: QueueRow.Item, next: String? = null): WallTile {
  val tab = row.tab
  val post = known.postOf(tab)
  return WallTile(
    row,
    type = post?.type,
    rating = postRating(tab, post),
    mark = when {
      tab.later -> WallMark.Later
      seen != null && tab.seenSinceKept(seen) -> WallMark.Seen
      else -> WallMark.None
    },
    current = tab.id == current,
    next = next,
  )
}

private class WallRow(val firstItem: Int, val current: Boolean)

internal fun openingItem(wall: List<WallBlock>, columns: Int): Int {
  val rows = mutableListOf<WallRow>()
  var item = 0
  for (block in wall) {
    rows += WallRow(item++, block.divider.source?.current == true)
    for (tiles in block.tiles.chunked(columns)) {
      rows += WallRow(item, tiles.any { it.current })
      item += tiles.size
    }
  }
  val opensAt = rows.indexOfFirst { it.current } - ROWS_ABOVE_CURRENT
  return if (opensAt > 0) rows[opensAt].firstItem else 0
}

internal const val YOURE_HERE = "You're here"
