package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.Stable
import dev.marzahn.sankaku.api.dto.TagType
import dev.marzahn.sankaku.data.PostType
import dev.marzahn.sankaku.features.grid.Rating
import dev.marzahn.sankaku.features.post.postTypeName
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.queue.SeenStore
import kotlin.time.Instant

internal sealed interface WallItem {
  val tab: TabState
  val key: String
  val spoken: String
  val current: Boolean
}

internal class WallDivider(
  val key: String,
  val title: String,
  val number: Int?,
  val listed: String?,
  private val placeWords: String? = null,
  val source: WallSource? = null,
) {
  val counts: List<String>
    get() = listOfNotNull(YOURE_HERE.takeIf { source?.current == true }, listed, placeWords)

  fun ofAFind() = WallDivider(key, title, number, listed, placeWords)
}

internal class WallSource(
  val tab: TabState,
  val tagType: TagType?,
  val isNew: Boolean,
  val current: Boolean,
  private val place: SourceProgress,
) {
  val progress: Float? get() = progressFraction(place)
  val line: QueueSubtitle get() = QueueSubtitle.Plain(sourceLine(tab, place, current, rating = null))
}

internal enum class WallMark { None, Later, Seen }

@Stable
internal data class WallTile(
  override val tab: TabState,
  val number: Int?,
  val adult: Boolean,
  private val from: String?,
  val type: PostType?,
  private val rating: Rating?,
  val mark: WallMark,
  override val current: Boolean,
  private val next: String? = null,
) : WallItem {
  override val key: String get() = tab.id.value
  val line: QueueSubtitle get() = lineWith(next = null)

  override val spoken: String
    get() = listOfNotNull(tab.title, type?.let(::postTypeName), lineWith(next).spoken).joinToString(", ")

  private fun lineWith(next: String?) =
    queueRowSubtitle(tab, current, seen = mark == WallMark.Seen, rating, from, next)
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
  val keptTime: (Instant) -> String?,
) {
  private val marks = HashMap<TabId, WallMark>()

  fun markOf(tab: TabState): WallMark = marks.getOrPut(tab.id) {
    when {
      tab.later -> WallMark.Later
      seen != null && tab.seenSinceKept(seen) -> WallMark.Seen
      else -> WallMark.None
    }
  }
}

internal fun queueWall(posts: WallPosts, facts: WallFacts, finds: WallFinds? = null): List<WallBlock> {
  val drafts = WallDrafts(posts, facts, finds?.staysListed.orEmpty()).listed()
  return finds?.putInto(drafts, posts.inTheRun, facts) ?: drafts.mapNotNull { it.finished(it.tiles) }
}

private class WallDrafts(
  private val posts: WallPosts,
  private val facts: WallFacts,
  private val onThePath: Set<TabId>,
) {
  private val listsAll = posts.filter == QueueFilter.All
  private val drafts = mutableListOf<WallDraft>()

  fun listed(): List<WallDraft> {
    for (row in posts.rows) {
      when (row) {
        is QueueRow.ClosedBlock -> drafts += WallDraft { closedDivider(row, countOf(it, row.lastKept)) }
        is QueueRow.Item -> if (row.tab.kind.isKept) addKept(row) else drafts += sourceDraft(row)
        is QueueRow.Inline, is QueueRow.HiddenByGOnly -> Unit
      }
    }
    return drafts.filter { it.tiles.isNotEmpty() || it.holdsFinds || it.standsAlone }
  }

  private fun addKept(row: QueueRow.Item) {
    val joinsLast = if (row.indented) drafts.isNotEmpty() else drafts.lastOrNull()?.sourceless == true
    if (!joinsLast) drafts += WallDraft(sourceless = true) { noSourceDivider(it, countOf(it, row.lastKept)) }
    if (posts.isListed(row.tab) || staysListed(row.tab)) drafts.last().tiles += facts.tile(row)
  }

  private fun sourceDraft(row: QueueRow.Item): WallDraft {
    val listsSource = listsAll && posts.isFound(row.tab)
    return WallDraft(
      source = row.tab.id,
      holdsFinds = listsSource,
      standsAlone = if (listsAll) posts.query == null else staysListed(row.tab),
    ) { facts.sourceDivider(row, countOf(it, row.lastKept)) }
  }

  private fun staysListed(tab: TabState): Boolean = tab.id in onThePath && posts.isFound(tab)

  private fun countOf(items: List<WallItem>, lastKept: Instant?): String? {
    val count = items.count { posts.isListed(it.tab) }
    if (count == 0) return null
    val word = when {
      posts.query != null -> "found"
      listsAll -> "kept"
      else -> posts.filter.postsWord
    }
    val time = lastKept?.let(facts.keptTime)
    return listOfNotNull("${grouped(count)} $word", time?.let { "last $it" }).joinToString(", ")
  }
}

internal class WallDraft(
  val source: TabId? = null,
  val sourceless: Boolean = false,
  val holdsFinds: Boolean = false,
  val standsAlone: Boolean = false,
  private val divider: (List<WallItem>) -> WallDivider,
) {
  val tiles = mutableListOf<WallTile>()

  fun finished(items: List<WallItem>, isAFind: Boolean = false): WallBlock? {
    if (items.isEmpty() && (isAFind || !standsAlone)) return null
    val divider = divider(items)
    return WallBlock(if (isAFind) divider.ofAFind() else divider, items)
  }
}

private fun closedDivider(row: QueueRow.ClosedBlock, listed: String?) =
  WallDivider("closed-${row.head.value}", row.source, row.number, listed)

private fun noSourceDivider(items: List<WallItem>, listed: String?): WallDivider {
  val number = items.firstNotNullOfOrNull { (it as? WallTile)?.number }
  return WallDivider("no-source-${items.first().key}", "No source", number, listed)
}

internal fun WallFacts.sourceDivider(row: QueueRow.Item, listed: String?): WallDivider {
  val tab = row.tab
  val place = tab.progressIn(size(tab))
  return WallDivider(
    key = tab.id.value,
    title = tab.title,
    number = row.number,
    listed = listed,
    placeWords = if (row.lastKept == null) placeWords(tab, place) else null,
    source = WallSource(
      tab,
      tagType = tab.oneTagKey()?.let(tagType),
      isNew = isNewSource(tab),
      current = tab.id == current,
      place = place,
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
    tab,
    row.number,
    row.adult,
    row.from,
    type = post?.type,
    rating = postRating(tab, post),
    mark = markOf(tab),
    current = tab.id == current,
    next = next,
  )
}

internal data class WallColumns(val count: Int, val largeFont: Boolean) {
  fun isALine(item: WallItem): Boolean = largeFont && item is WallSearchToCome

  fun spanOf(item: WallItem): Int = if (isALine(item)) count else 1

  fun rowsOf(items: List<WallItem>): List<List<WallItem>> = buildList<MutableList<WallItem>> {
    var room = 0
    for (item in items) {
      if (spanOf(item) > room) {
        add(mutableListOf())
        room = count
      }
      last() += item
      room -= spanOf(item)
    }
  }
}

internal class WallRow(val firstItem: Int, val part: WallPart, val isALine: Boolean, val current: Boolean)

internal fun wallRows(parts: List<WallPart>, columns: WallColumns): List<WallRow> {
  val rows = mutableListOf<WallRow>()
  var item = 0
  for (part in parts) {
    rows += WallRow(item++, part, isALine = true, part.divider?.source?.current == true)
    for (tiles in columns.rowsOf(part.tiles)) {
      rows += WallRow(item, part, columns.isALine(tiles.first()), tiles.any { it.current })
      item += tiles.size
    }
  }
  return rows
}

internal fun openingItem(rows: List<WallRow>): Int {
  val opensAt = rows.indexOfFirst { it.current } - ROWS_ABOVE_CURRENT
  return if (opensAt > 0) rows[opensAt].firstItem else 0
}

internal const val YOURE_HERE = "You're here"
