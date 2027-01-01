package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.api.dto.TagType
import dev.marzahn.sankaku.data.PostType
import dev.marzahn.sankaku.features.grid.Rating
import dev.marzahn.sankaku.features.post.postTypeName
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.queue.SeenStore

internal class WallBlock(val divider: WallDivider, val tiles: List<WallTile>)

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
  val current: Boolean,
) {
  val tab: TabState get() = row.tab
  val adult: Boolean get() = row.adult
  val key: String get() = tab.id.value

  val spoken: String
    get() {
      val subtitle = queueRowSubtitle(tab, current, seen = mark == WallMark.Seen, rating, row.from)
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

internal fun queueWall(rows: List<QueueRow>, filter: QueueFilter, facts: WallFacts): List<WallBlock> {
  val blocks = mutableListOf<BlockDraft>()
  for (row in rows) {
    when (row) {
      is QueueRow.ClosedBlock -> blocks += BlockDraft { closedDivider(row, it, filter) }
      is QueueRow.Item -> if (row.tab.kind.isKept) {
        val joinsLast = if (row.indented) blocks.isNotEmpty() else blocks.lastOrNull()?.sourceless == true
        if (!joinsLast) blocks += BlockDraft(sourceless = true) { noSourceDivider(it, filter) }
        blocks.last().tiles += facts.tile(row)
      } else {
        blocks += BlockDraft { facts.sourceDivider(row.tab, filter.counted(it)) }
      }
      is QueueRow.Inline, is QueueRow.HiddenByGOnly -> Unit
    }
  }
  return blocks.map { WallBlock(it.divider(it.tiles), it.tiles) }
}

private class BlockDraft(val sourceless: Boolean = false, val divider: (List<WallTile>) -> WallDivider) {
  val tiles = mutableListOf<WallTile>()
}

private fun QueueFilter.counted(tiles: List<WallTile>): String? {
  val word = when (this) {
    QueueFilter.All, QueueFilter.Kept -> "kept"
    QueueFilter.Unseen -> "unseen"
    QueueFilter.Later -> "later"
  }
  return if (tiles.isEmpty()) null else "${grouped(tiles.size)} $word"
}

private fun closedDivider(row: QueueRow.ClosedBlock, tiles: List<WallTile>, filter: QueueFilter) =
  WallDivider("closed-${row.head.value}", row.source, listOfNotNull(filter.counted(tiles)))

private fun noSourceDivider(tiles: List<WallTile>, filter: QueueFilter) =
  WallDivider("no-source-${tiles.first().key}", "No source", listOfNotNull(filter.counted(tiles)))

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

private fun WallFacts.tile(row: QueueRow.Item): WallTile {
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
