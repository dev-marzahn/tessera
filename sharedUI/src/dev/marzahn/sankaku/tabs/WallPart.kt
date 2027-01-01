package dev.marzahn.sankaku.tabs

internal sealed interface WallPart {
  val key: String
  val name: String
  val divider: WallDivider? get() = null
  val tiles: List<WallItem> get() = emptyList()
}

internal class WallBlock(override val divider: WallDivider, override val tiles: List<WallItem>) : WallPart {
  override val key: String get() = divider.key
  override val name: String get() = divider.title
}

internal class WallFoundSource(override val divider: WallDivider) : WallPart {
  override val key: String get() = "found-${divider.key}"
  override val name: String get() = divider.title
}

internal class WallHeading(override val key: String, override val name: String) : WallPart

internal class WallMessage(override val name: String) : WallPart {
  override val key: String get() = "message"
}

internal class WallClosed(val row: ClosedRow) : WallPart {
  override val key: String get() = "recently-closed-${row.closed.key}"
  override val name: String get() = RECENTLY_CLOSED
}

internal fun wallParts(
  posts: WallPosts,
  blocks: List<WallBlock>,
  facts: WallFacts,
  closed: ClosedRows,
): List<WallPart> = when {
  posts.inTheRun != null -> if (posts.inTheRun.isEmpty()) listOf(posts.nothingListed()) + blocks else blocks
  posts.query == null -> blocks + wallEnd(posts, closed)
  else -> foundInTheQueue(posts, blocks, facts).ifEmpty { listOf(posts.nothingListed()) }
}

private fun WallPosts.nothingListed() = WallMessage(
  if (query == null) "No ${filter.postsWord} posts in the queue" else "Nothing in the queue matches “$query”",
)

private fun foundInTheQueue(posts: WallPosts, blocks: List<WallBlock>, facts: WallFacts): List<WallPart> = buildList {
  addAll(foundSources(posts, blocks, facts))
  if (posts.foundPosts > 0) add(WallHeading("found posts", "Kept posts · ${grouped(posts.foundPosts)}"))
  addAll(blocks)
}

private fun foundSources(posts: WallPosts, blocks: List<WallBlock>, facts: WallFacts): List<WallPart> {
  val finds = blocks.findsInOrder().toSet()
  return posts.rows.filterIsInstance<QueueRow.Item>()
    .filter { !it.tab.kind.isKept && posts.isFound(it.tab) && it.tab.id !in finds }
    .map { WallFoundSource(facts.sourceDivider(it, listed = null)) }
}

private fun wallEnd(posts: WallPosts, closed: ClosedRows): List<WallPart> = buildList {
  val hidden = posts.rows.filterIsInstance<QueueRow.HiddenByGOnly>().sumOf { it.count }
  if (hidden > 0) add(hiddenByGOnly("hidden", hidden))
  if (closed.rows.isNotEmpty() || closed.hidden > 0) add(WallHeading(RECENTLY_CLOSED, RECENTLY_CLOSED))
  closed.rows.mapTo(this, ::WallClosed)
  if (closed.hidden > 0) add(hiddenByGOnly("closed-hidden", closed.hidden))
}

private fun hiddenByGOnly(key: String, count: Int) = WallHeading(key, "Hidden by G only · $count")

internal fun recentlyClosedItem(rows: List<WallRow>): Int? =
  rows.firstOrNull { it.part.key == RECENTLY_CLOSED }?.firstItem

private const val RECENTLY_CLOSED = "Recently closed"
