package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.Feed
import dev.marzahn.sankaku.isBooks
import dev.marzahn.sankaku.features.grid.Rating
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.queue.SeenStore
import kotlin.time.Instant

internal sealed interface QueueRow {
  class Item(
    val tab: TabState,
    val position: Int,
    val indented: Boolean,
    val adult: Boolean,
    val from: String? = null,
    val line: BlockLine? = null,
    val fold: Fold? = null,
    val lastKept: Instant? = null,
    val number: Int? = null,
    val headsBlock: Boolean = !indented,
  ) : QueueRow {
    val shownNumber: Int? get() = number.takeIf { headsBlock }

    fun copy(
      indented: Boolean = this.indented,
      from: String? = this.from,
      line: BlockLine? = this.line,
      fold: Fold? = this.fold,
      lastKept: Instant? = this.lastKept,
    ) = Item(tab, position, indented, adult, from, line, fold, lastKept, number, headsBlock)
  }

  class ClosedBlock(
    val head: TabId,
    val source: String,
    val count: Int,
    val fold: Fold? = null,
    val lastKept: Instant? = null,
    val number: Int? = null,
  ) : QueueRow {
    val title: String get() = "from $source"

    fun copy(fold: Fold? = this.fold, lastKept: Instant? = this.lastKept) =
      ClosedBlock(head, source, count, fold, lastKept, number)
  }

  class Inline(val closed: ClosedTab) : QueueRow

  class HiddenByGOnly(val count: Int) : QueueRow
}

internal enum class BlockLine { Head, Through, End }

internal class FoldMarks(val later: Int, val seen: Int, val notSeen: Int)

internal class Fold(
  val head: TabId,
  val kept: Int,
  val marks: FoldMarks?,
  val pictures: List<Route>,
  val open: Boolean,
) {
  val startsWithLater: Boolean get() = marks != null && marks.later > 0

  val parts: List<String>
    get() = if (marks == null) {
      listOf("${grouped(kept)} kept")
    } else {
      listOfNotNull(
        marks.later.takeIf { it > 0 }?.let { "${grouped(it)} later" },
        marks.seen.takeIf { it > 0 }?.let { "${grouped(it)} seen" },
        marks.notSeen.takeIf { it > 0 }?.let { "${grouped(it)} not seen" },
      )
    }

  val label: String get() = parts.joinToString(" · ")
}

internal enum class QueueFilter { All, Kept, Unseen, Later }

internal class ListedRun(val kind: KeptRunKind, val ids: List<TabId>)

internal fun isStartedSource(tab: TabState): Boolean = hasPreview(tab.top) && !isNewSource(tab)

internal class QueueListing(
  val rows: List<QueueRow>,
  val keptPosts: List<TabState>,
  val unseenKept: List<TabState>,
  val later: List<TabState>,
  val newSources: Int,
  val counted: Int,
  val keptCounts: Map<TabId, Int>,
  val followingTab: TabState?,
  val followingKept: Int,
  val clearStatus: ClearViewedStatus?,
  val keptSeenToday: Int,
  val postIds: Set<String>,
) {
  fun postsOf(filter: QueueFilter): List<TabState>? = when (filter) {
    QueueFilter.All -> null
    QueueFilter.Kept -> keptPosts
    QueueFilter.Unseen -> unseenKept
    QueueFilter.Later -> later
  }

  fun runOf(filter: QueueFilter): ListedRun? {
    val kind = when (filter) {
      QueueFilter.All -> return null
      QueueFilter.Kept -> KeptRunKind.Kept
      QueueFilter.Unseen -> KeptRunKind.Unseen
      QueueFilter.Later -> KeptRunKind.Later
    }
    return postsOf(filter)?.takeUnless { it.isEmpty() }?.let { posts -> ListedRun(kind, posts.map { it.id }) }
  }
}

private class TabFacts(
  val index: Int,
  val tab: TabState,
  val top: Route?,
  val kind: QueueKind,
  val position: Int,
  val head: TabId,
  val member: Boolean,
  val startsClosedBlock: Boolean,
  val number: Int?,
  val closedSource: List<String>?,
  val block: TabId?,
  val knownPost: TabPost?,
  val adult: Boolean,
  val hiddenByGOnly: Boolean,
  val isLater: Boolean,
  val isSeen: Boolean,
  val keptAt: Instant?,
) {
  val isViewed: Boolean get() = isLater || isSeen
  val inKeptBlock: Boolean get() = member && block != null && block != tab.id
}

private class KeptBlock(var lastKept: Instant, val posts: MutableList<TabState>)

private class KeptAccumulator {
  val counts = mutableMapOf<TabId, Int>()
  private val byBlock = LinkedHashMap<TabId, KeptBlock>()
  private var visibleInBlocks = 0
  val unseenPosts = mutableListOf<TabState>()

  fun record(facts: TabFacts) {
    val tabBlock = facts.block
    if (tabBlock != null && tabBlock != facts.tab.id) {
      counts[tabBlock] = (counts[tabBlock] ?: 0) + 1
    }
    if (!facts.kind.isKept || facts.hiddenByGOnly || !facts.inKeptBlock) return
    val block = tabBlock ?: return
    val at = facts.keptAt ?: EPOCH
    val group = byBlock.getOrPut(block) { KeptBlock(at, mutableListOf()) }
    if (at > group.lastKept) group.lastKept = at
    group.posts += facts.tab
    visibleInBlocks++
    if (!facts.isViewed) unseenPosts += facts.tab
  }

  fun posts(): List<TabState> {
    if (visibleInBlocks == 0) return emptyList()
    val ordered = if (byBlock.size <= 1) byBlock.values else byBlock.values.sortedByDescending { it.lastKept }
    return ArrayList<TabState>(visibleInBlocks).apply {
      for (group in ordered) addAll(group.posts)
    }
  }

  fun lastKeptByBlock(): Map<TabId, Instant> = byBlock.mapValues { it.value.lastKept }

  fun visibleInBlock(block: TabId): Int = byBlock[block]?.posts?.size ?: 0
}

private class LaterAccumulator {
  val posts = mutableListOf<TabState>()

  fun record(facts: TabFacts) {
    if (facts.isLater && !facts.hiddenByGOnly) posts += facts.tab
  }
}

private class TodayAccumulator(private val seenToday: ((TabState, Route?) -> Boolean)?) {
  var keptSeenToday = 0
    private set

  fun record(facts: TabFacts) {
    if (seenToday != null && seenToday(facts.tab, facts.top)) {
      keptSeenToday++
    }
  }
}

private class FollowingAccumulator {
  var tab: TabState? = null
    private set

  fun record(facts: TabFacts) {
    val top = facts.top
    if (tab == null &&
      facts.kind == QueueKind.Feed &&
      top is Route.Grid &&
      QueueKind.feedOf(top.tags) == Feed.Following
    ) {
      tab = facts.tab
    }
  }
}

private class ClearAccumulator {
  private var total = 0
  private var viewed = 0

  fun record(isViewed: Boolean) {
    total++
    if (isViewed) viewed++
  }

  fun status() = ClearViewedStatus(viewed, total > 0 && viewed == total)
}

private class PendingBlock(
  val header: QueueRow,
  val head: TabId,
  val open: Boolean,
) {
  var keptCount: Int = 0
    private set
  private var seenCount: Int = 0
  private var laterCount: Int = 0
  val pictures = ArrayList<Route>(FOLD_PICTURES)
  val under = mutableListOf<QueueRow>()

  fun count(facts: TabFacts) {
    keptCount++
    if (facts.isLater) laterCount++
    if (facts.isSeen) seenCount++
  }

  fun fold(marksKnown: Boolean): Fold = Fold(
    head = head,
    kept = keptCount,
    marks = if (marksKnown) FoldMarks(laterCount, seenCount, keptCount - laterCount - seenCount) else null,
    pictures = pictures,
    open = open,
  )
}

private fun QueueRow.withFold(fold: Fold): QueueRow = when (this) {
  is QueueRow.ClosedBlock -> copy(fold = fold)
  is QueueRow.Item -> copy(fold = fold)
  else -> this
}

private fun QueueRow.withLastKept(at: Instant): QueueRow = when (this) {
  is QueueRow.ClosedBlock -> copy(lastKept = at)
  is QueueRow.Item -> copy(lastKept = at)
  else -> this
}

private class BlockStepper {
  var blocks: Int = 0
    private set
  private var counted: Int = 0
  private var feedBlock = false
  private var prevClosedSource: List<String>? = null
  private var prevBlock: TabId? = null
  private var prevHead: TabId? = null

  fun step(
    index: Int,
    tab: TabState,
    gOnly: Boolean,
    seenCheck: ((TabState, Route?) -> Boolean)?,
    postLookup: (TabState, Route?) -> TabPost?,
  ): TabFacts {
    val top = tab.top
    val kind = queueKind(top)
    val position = counted
    if (kind != QueueKind.Feed) counted++
    val closedSource = tab.closedSource
    val tabBlock = tab.block
    val currentHead = tabBlock ?: tab.id
    val member: Boolean
    val startsClosedBlock: Boolean
    val number: Int?
    if (closedSource != null) {
      member = true
      startsClosedBlock = index == 0 || prevClosedSource == null || prevBlock != tabBlock
      if (startsClosedBlock) blocks++
      feedBlock = false
      number = blocks
    } else if (tabBlock != null && index > 0 && prevHead == tabBlock) {
      member = true
      startsClosedBlock = false
      number = if (feedBlock) null else blocks
    } else {
      member = false
      startsClosedBlock = false
      feedBlock = kind == QueueKind.Feed
      if (!feedBlock) blocks++
      number = if (feedBlock) null else blocks
    }
    prevClosedSource = closedSource
    prevBlock = tabBlock
    prevHead = currentHead

    val knownPost = postLookup(tab, top)
    val adult = isAdult(top) { knownPost?.rating }
    val hiddenByGOnly = gOnly && adult
    val isLater = kind.isKept && tab.isLaterFor(top)
    val isSeen = kind.isKept && !isLater && seenCheck?.invoke(tab, top) == true
    val keptAt = if (kind.isKept) tab.keptAtFor(top) else null
    return TabFacts(
      index = index,
      tab = tab,
      top = top,
      kind = kind,
      position = position,
      head = currentHead,
      member = member,
      startsClosedBlock = startsClosedBlock,
      number = number,
      closedSource = closedSource,
      block = tabBlock,
      knownPost = knownPost,
      adult = adult,
      hiddenByGOnly = hiddenByGOnly,
      isLater = isLater,
      isSeen = isSeen,
      keptAt = keptAt,
    )
  }
}

private class RowBuilder(
  private val inlineAt: Int,
  inline: ClosedTab?,
  private val query: String?,
  private val listing: Listing,
  private val open: Set<TabId>?,
  private val marksKnown: Boolean,
) {
  private val reordersByKept = listing is Listing.KeptBlocks
  private val liftsSources = !reordersByKept && query != null
  private val lastKept = (listing as? Listing.KeptBlocks)?.lastKept.orEmpty()
  private val out = mutableListOf<QueueRow>()
  private val blocks = mutableListOf<Pair<Instant, List<QueueRow>>>()
  private val liftedSources = mutableListOf<QueueRow>()
  private val liftedHeads = mutableSetOf<TabId>()
  private var pending: PendingBlock? = null
  private var unplaced: ClosedTab? = inline
  private var hidden = 0
  private var headListed = false
  private var closedRow: QueueRow.ClosedBlock? = null
  private var closedRowListed = false
  private var headName: String? = null
  private var blockHead: TabState? = null

  fun onTab(tabs: List<TabState>, facts: TabFacts) {
    val tab = facts.tab
    val top = facts.top
    val kind = facts.kind
    val position = facts.position
    val member = facts.member
    val number = facts.number
    val closedSource = facts.closedSource
    val tabBlock = facts.block
    val adult = facts.adult
    if (facts.startsClosedBlock && closedSource != null) {
      val count = closedBlockSize(tabs, facts.index, tabBlock)
      closedRow = QueueRow.ClosedBlock(facts.head, closedSourceName(closedSource, tab.tagNames), count, number = number)
      closedRowListed = false
    } else if (!member) {
      headListed = false
    }
    if (!member) blockHead = tab
    if (facts.hiddenByGOnly) {
      hidden++
      return
    }
    val block = if (closedSource != null) tabBlock else blockHead?.id
    if (!listing.lists(tab, block, member)) return
    if (query != null && !matchesFind(query, tab, facts.knownPost)) return

    val rawIndented = closedSource != null || (member && headListed)
    val indented = rawIndented && !(liftsSources && closedSource == null && tabBlock in liftedHeads)
    val from = when {
      closedSource != null -> closedSourceName(closedSource, tab.tagNames)
      rawIndented -> headName
      member && query != null -> blockHead?.title
      else -> null
    }
    if (!member) {
      headListed = true
      headName = tab.title
    }
    val inlineRow = unplaced?.takeIf { facts.index >= inlineAt }?.let {
      unplaced = null
      QueueRow.Inline(it)
    }
    if (liftsSources && !indented && !kind.isKept) {
      if (inlineRow != null) appendUnder(inlineRow)
      liftedHeads += tab.id
      liftedSources += QueueRow.Item(
        tab,
        position,
        indented = false,
        adult = adult,
        from = from,
        number = number,
        headsBlock = !member,
      )
      return
    }
    val startsBlock = !indented || (closedSource != null && !closedRowListed)
    if (startsBlock) {
      if (inlineRow != null) appendUnder(inlineRow)
      flush()
      if (closedSource != null) {
        val header = closedRow ?: return
        closedRowListed = true
        pending = PendingBlock(header, header.head, open = open == null || header.head in open)
      } else {
        val item = QueueRow.Item(
          tab,
          position,
          indented = false,
          adult = adult,
          from = from,
          number = number,
          headsBlock = !member,
        )
        pending = PendingBlock(item, tab.id, open = open == null || tab.id in open)
        return
      }
    } else if (inlineRow != null) {
      appendUnder(inlineRow)
    }
    val current = pending
    if (current != null) {
      current.count(facts)
      if (current.pictures.size < FOLD_PICTURES && top != null) current.pictures += top
      if (open == null || current.open) {
        current.under += QueueRow.Item(
          tab,
          position,
          indented = true,
          adult = adult,
          from = from,
          number = number,
          headsBlock = !member,
        )
      }
    } else {
      out += QueueRow.Item(
        tab,
        position,
        indented = true,
        adult = adult,
        from = from,
        number = number,
        headsBlock = !member,
      )
    }
  }

  fun finish(): List<QueueRow> {
    unplaced?.let { appendUnder(QueueRow.Inline(it)) }
    flush()
    val listed = when {
      reordersByKept -> {
        val result = ArrayList<QueueRow>(out.size + blocks.sumOf { it.second.size } + 1)
        result += out
        blocks.sortedByDescending { it.first }.forEach { result += it.second }
        result
      }
      liftsSources -> {
        val result = ArrayList<QueueRow>(liftedSources.size + out.size + 1)
        result += liftedSources
        result += out
        result
      }
      else -> out
    }
    if (hidden > 0) listed += QueueRow.HiddenByGOnly(hidden)
    return withBlockLines(listed)
  }

  private fun appendUnder(row: QueueRow) {
    pending?.under?.add(row) ?: out.add(row)
  }

  private fun flush() {
    val current = pending ?: return
    pending = null
    val header = if (current.keptCount == 0 || open == null) {
      current.header
    } else {
      current.header.withFold(current.fold(marksKnown))
    }
    if (reordersByKept) {
      val blockHeadId = when (header) {
        is QueueRow.ClosedBlock -> header.head
        is QueueRow.Item -> header.tab.head
        else -> current.head
      }
      val at = lastKept[blockHeadId] ?: EPOCH
      val group = ArrayList<QueueRow>(1 + current.under.size)
      group += header.withLastKept(at)
      group += current.under
      blocks += at to group
    } else {
      out += header
      out += current.under
    }
  }
}

internal fun queueListing(
  tabs: List<TabState>,
  closed: List<ClosedTab>,
  inline: ClosedTab?,
  query: String?,
  gOnly: Boolean,
  filter: QueueFilter = QueueFilter.All,
  open: Set<TabId>? = null,
  seen: SeenStore? = null,
  startOfToday: Instant? = null,
  known: Map<String, TabPost> = emptyMap(),
  staysListed: Set<TabId> = emptySet(),
): QueueListing = buildQueueListing(
  tabs = tabs,
  closed = closed,
  inline = inline,
  query = query,
  gOnly = gOnly,
  filter = filter,
  open = open,
  seenCheck = if (seen != null) ({ tab, top -> tab.seenSinceKept(top, seen) }) else null,
  seenToday = if (seen != null && startOfToday != null) {
    { tab, top -> tab.seenSinceKept(top, seen, startOfToday) }
  } else {
    null
  },
  postLookup = { _, top -> if (known.isEmpty()) null else (top as? Route.Post)?.let { known[it.id] } },
  staysListed = staysListed,
)

internal fun queueRows(
  tabs: List<TabState>,
  closed: List<ClosedTab>,
  inline: ClosedTab?,
  query: String?,
  gOnly: Boolean,
  filter: QueueFilter = QueueFilter.All,
  open: Set<TabId>? = null,
  seen: (TabState) -> Boolean = { false },
  post: (TabState) -> TabPost?,
): List<QueueRow> = buildQueueListing(
  tabs = tabs,
  closed = closed,
  inline = inline,
  query = query,
  gOnly = gOnly,
  filter = filter,
  open = open,
  seenCheck = { tab, _ -> seen(tab) },
  seenToday = null,
  postLookup = { tab, _ -> post(tab) },
  staysListed = emptySet(),
).rows

private fun buildQueueListing(
  tabs: List<TabState>,
  closed: List<ClosedTab>,
  inline: ClosedTab?,
  query: String?,
  gOnly: Boolean,
  filter: QueueFilter,
  open: Set<TabId>?,
  staysListed: Set<TabId>,
  seenCheck: ((TabState, Route?) -> Boolean)?,
  seenToday: ((TabState, Route?) -> Boolean)?,
  postLookup: (TabState, Route?) -> TabPost?,
): QueueListing {
  val marksKnown = seenCheck != null
  val inlineAt = inline?.let { closed.first { c -> c == it }.index } ?: 0
  val inlineBuilder = if (filter == QueueFilter.All) {
    RowBuilder(inlineAt, inline, query, Listing.Everything, open, marksKnown)
  } else {
    null
  }
  val deferredFacts = if (inlineBuilder == null) ArrayList<TabFacts>(tabs.size) else null
  val stepper = BlockStepper()
  val kept = KeptAccumulator()
  val later = LaterAccumulator()
  val today = TodayAccumulator(seenToday)
  val following = FollowingAccumulator()
  val clear = ClearAccumulator()
  var newSources = 0
  val postIds = HashSet<String>()

  for (index in tabs.indices) {
    val facts = stepper.step(index, tabs[index], gOnly, seenCheck, postLookup)
    val top = facts.top
    if (top is Route.Post) postIds += top.id
    following.record(facts)
    if (facts.head == facts.tab.id && hasPreview(top) && !facts.tab.topIsTouchedGrid && !facts.hiddenByGOnly) {
      newSources++
    }
    if (facts.kind.isKept) {
      clear.record(facts.isViewed)
      today.record(facts)
      later.record(facts)
    }
    kept.record(facts)
    if (inlineBuilder != null) {
      inlineBuilder.onTab(tabs, facts)
    } else {
      deferredFacts?.add(facts)
    }
  }

  val alsoListed = if (staysListed.isEmpty()) emptyList() else tabs.filter { it.id in staysListed }
  val unseenKept = if (marksKnown) kept.unseenPosts else emptyList()
  val rows = inlineBuilder?.finish() ?: buildFilteredRows(
    tabs = tabs,
    facts = deferredFacts.orEmpty(),
    inlineAt = inlineAt,
    inline = inline,
    query = query,
    listing = when (filter) {
      QueueFilter.All -> Listing.Everything
      QueueFilter.Kept -> Listing.KeptBlocks(kept.lastKeptByBlock(), staysListed)
      QueueFilter.Unseen -> Listing.OnlyPosts(unseenKept + alsoListed)
      QueueFilter.Later -> Listing.OnlyPosts(later.posts + alsoListed)
    },
    open = open,
    marksKnown = marksKnown,
  )
  if (closed.isNotEmpty()) {
    for (entry in closed) {
      for (member in entry.members) {
        (member.top as? Route.Post)?.let { postIds += it.id }
      }
    }
  }
  return QueueListing(
    rows = rows,
    keptPosts = kept.posts(),
    unseenKept = unseenKept,
    later = later.posts,
    newSources = newSources,
    counted = stepper.blocks,
    keptCounts = kept.counts,
    followingTab = following.tab,
    followingKept = following.tab?.let { kept.visibleInBlock(it.id) } ?: 0,
    clearStatus = if (marksKnown) clear.status() else null,
    keptSeenToday = today.keptSeenToday,
    postIds = postIds,
  )
}

private fun buildFilteredRows(
  tabs: List<TabState>,
  facts: List<TabFacts>,
  inlineAt: Int,
  inline: ClosedTab?,
  query: String?,
  listing: Listing,
  open: Set<TabId>?,
  marksKnown: Boolean,
): List<QueueRow> {
  val builder = RowBuilder(inlineAt, inline, query, listing, open, marksKnown)
  for (item in facts) builder.onTab(tabs, item)
  return builder.finish()
}

private val EPOCH = Instant.fromEpochSeconds(0)

private fun closedBlockSize(tabs: List<TabState>, start: Int, block: TabId?): Int {
  var count = 1
  while (start + count < tabs.size) {
    val next = tabs[start + count]
    if (next.closedSource == null || next.block != block) break
    count++
  }
  return count
}

private sealed interface Listing {
  fun lists(tab: TabState, block: TabId?, member: Boolean): Boolean

  data object Everything : Listing {
    override fun lists(tab: TabState, block: TabId?, member: Boolean) = true
  }

  class KeptBlocks(val lastKept: Map<TabId, Instant>, private val staysListed: Set<TabId>) : Listing {
    override fun lists(tab: TabState, block: TabId?, member: Boolean) =
      block != null && (block in lastKept || block in staysListed)
  }

  class OnlyPosts(posts: List<TabState>) : Listing {
    private val ids = posts.mapTo(mutableSetOf()) { it.id }
    private val blocks = posts.mapTo(mutableSetOf()) { it.block ?: it.id }

    override fun lists(tab: TabState, block: TabId?, member: Boolean) =
      tab.id in ids || (!member && block in blocks)
  }
}

private const val FOLD_PICTURES = 3

private fun withBlockLines(rows: List<QueueRow>): List<QueueRow> {
  if (rows.isEmpty()) return rows
  val out = ArrayList<QueueRow>(rows)
  var nextKept = false
  for (index in rows.lastIndex downTo 0) {
    val row = rows[index]
    if (row is QueueRow.Inline) continue
    if (row is QueueRow.Item) {
      val line = when {
        row.indented -> if (nextKept) BlockLine.Through else BlockLine.End
        nextKept -> BlockLine.Head
        else -> null
      }
      if (line != null) out[index] = row.copy(line = line)
      nextKept = row.indented
    } else {
      nextKept = false
    }
  }
  return out
}

internal class ClosedRow(val closed: ClosedTab, val shown: ClosedTab.Member, val adult: Boolean)

internal data class ClosedRows(val rows: List<ClosedRow>, val hidden: Int)

internal fun closedRows(closed: List<ClosedTab>, gOnly: Boolean, post: (Route.Post) -> TabPost?): ClosedRows {
  var hidden = 0
  val rows = closed.asReversed().mapNotNull { entry ->
    val adult = { member: ClosedTab.Member -> isAdult(member.top) { post(it)?.rating } }
    val shown = if (gOnly) entry.members.firstOrNull { !adult(it) } else entry.members.first()
    if (shown == null) {
      hidden++
      null
    } else {
      ClosedRow(entry, shown, adult(shown))
    }
  }
  return ClosedRows(rows, hidden)
}

internal fun isAdult(tab: TabState, post: TabPost?): Boolean = isAdult(tab.top) { post?.rating }

internal fun isAdult(top: Route?, knownRating: (Route.Post) -> String?): Boolean = when (top) {
  is Route.Post -> postRating(top, knownRating(top)) != Rating.G
  is Route.Grid -> Rating.G !in searchRatings(top.tags)
  is Route.Books -> Rating.G !in searchRatings(top.tags)
  is Route.BookSeries -> Rating.G !in searchRatings(top.tags)
  is Route.Book -> Rating.ofCode(top.rating) != Rating.G
  null -> false
}

internal fun postRating(tab: TabState, post: TabPost?): Rating? =
  (tab.top as? Route.Post)?.let { postRating(it, post?.rating) }

private fun postRating(top: Route.Post, knownRating: String?): Rating? = Rating.ofCode(top.rating ?: knownRating)

internal fun searchRatings(tags: List<String>): Set<Rating> =
  tags.fold(Rating.entries.toSet()) { ratings, tag -> Rating.of(tag)?.let(ratings::intersect) ?: ratings }

internal fun sourceLine(tab: TabState, progress: SourceProgress?, current: Boolean, rating: Rating?): String {
  val parts = mutableListOf<String>()
  val tags = (tab.top as? Route.Grid)?.tags.orEmpty()
  parts += orderLead(tags)
  parts += notesButOrder(tags)
  val size = progress?.size
  val positionInSize = progress?.positionInSize()
  when {
    positionInSize != null -> parts += positionInSize
    progress?.position != null || tab.place != null -> {
      size?.let { parts += sizeWords(it, alone = true) }
      parts += "place kept"
    }
    size != null -> parts += sizeWords(size, alone = true)
    else -> tab.mosaic?.posts?.takeIf { it > 0 }?.let { parts += postsWords(it) }
  }
  originText(tab)?.let { parts += it }
  if (rating != null && rating != Rating.G) parts += rating.badge
  if (current) parts += "current"
  return parts.joinToString(" · ")
}

internal fun SourceProgress.positionInSize(): String? {
  if (position == null || size == null) return null
  return "${grouped(position)} of ${sizeWords(size, alone = false)}"
}

internal fun originText(tab: TabState): String? =
  tab.refinedFrom?.let { "from $it" }
    ?: tab.foundOn?.takeIf { tab.backStackSize == 1 }?.let { foundRowText(it, tab.tagNames) }

internal fun sizeWords(size: SourceSize, alone: Boolean): String {
  val (count, number) = when (size) {
    is SourceSize.About -> size.posts to "about ${grouped(size.posts)}"
    is SourceSize.Counted -> size.posts to "${grouped(size.posts)}${if (size.more) "+" else ""}"
  }
  val exact = size is SourceSize.Counted && !size.more
  return when {
    !alone -> number
    exact -> postsWords(count)
    else -> "$number posts"
  }
}

internal fun postsWords(count: Int): String = when (count) {
  0 -> "no posts"
  1 -> "1 post"
  else -> "${grouped(count)} posts"
}

internal fun progressFraction(progress: SourceProgress?): Float? {
  val position = progress?.position ?: return null
  val total = when (val size = progress.size ?: return null) {
    is SourceSize.About -> size.posts
    is SourceSize.Counted -> if (size.more) return null else size.posts
  }
  if (total <= 0) return null
  return (position.toFloat() / total).coerceIn(0f, 1f)
}

internal fun grouped(n: Int): String = n.toString().reversed().chunked(3).joinToString(",").reversed()

internal fun queueRowSubtitle(
  tab: TabState,
  current: Boolean,
  seen: Boolean,
  rating: Rating?,
  from: String? = null,
  extra: String? = null,
): QueueSubtitle {
  val tail = buildList {
    if (rating != null && rating != Rating.G) add(rating.badge)
    if (current) add("current")
    if (extra != null) add(extra)
  }
  val head = when (tab.kind) {
    QueueKind.KeptPost, QueueKind.KeptBook -> return QueueSubtitle.Kept(
      later = tab.later,
      book = tab.kind == QueueKind.KeptBook,
      from = from,
      seen = seen && !tab.later,
      tail = tail,
    )
    QueueKind.Source -> buildList {
      add(if (tab.top?.isBooks == true) BOOKS_TITLE else "Grid")
      (tab.top as? Route.Grid)?.let { addAll(filterNotes(it.tags)) }
      val loaded = tab.mosaic?.posts?.takeIf { it > 0 }
      if (tab.place != null) add("place kept") else if (loaded != null) add(postsWords(loaded))
      originText(tab)?.let(::add)
    }
    QueueKind.Feed -> listOf("Feed")
    QueueKind.Other -> listOf("Item")
  }
  return QueueSubtitle.Plain((head + tail).joinToString(" · "))
}
