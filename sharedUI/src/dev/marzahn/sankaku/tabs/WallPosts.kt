package dev.marzahn.sankaku.tabs

internal class WallPosts(
  private val listing: QueueListing,
  val filter: QueueFilter,
  val query: String?,
  private val facts: WallFacts,
) {
  val rows: List<QueueRow> get() = listing.rows
  private val found: Set<TabState>? = query?.let { words ->
    val listed = rows.filterIsInstance<QueueRow.Item>().map { it.tab }
    val searched = (listed + listing.keptPosts + listing.later).toSet()
    searched.filterTo(HashSet()) { matchesFind(words, it, facts.known.postOf(it)) }
  }
  private val kept = listing.keptPosts.filter(::isFound)
  private val unseen = listing.unseenKept.filter(::isFound)
  private val later = listing.later.filter(::isFound)
  val foundPosts: Int = found?.count { it.kind.isKept } ?: 0

  val inTheRun: Set<TabId>? = if (filter == QueueFilter.All) null else toGoThrough(filter).ids().toSet()
  val run: ListedRun? = inTheRun?.ifEmpty { null }?.let { ListedRun(filter.runKind, it.toList()) }

  fun isFound(tab: TabState): Boolean = found == null || tab in found

  fun isListed(tab: TabState): Boolean =
    if (inTheRun == null) tab.kind.isKept && isFound(tab) else tab.id in inTheRun

  fun toGoThrough(choice: QueueFilter): List<TabState> = when (choice) {
    QueueFilter.Kept -> kept
    QueueFilter.All, QueueFilter.Unseen -> unseen
    QueueFilter.Later -> later
  }

  fun start(): TabState? {
    val posts = toGoThrough(filter)
    if (filter != QueueFilter.Kept || posts.isEmpty()) return posts.firstOrNull()
    return facts.seen?.let { history -> keptRunStart(posts) { it.seenSinceKept(history) } }
  }
}

internal fun TabsController.goThrough(posts: WallPosts, at: TabState) {
  val ids = posts.toGoThrough(posts.filter).ids()
  when (posts.filter.runKind) {
    KeptRunKind.Kept -> startKeptRun(ids, at.id)
    KeptRunKind.Unseen -> startUnseenRun(ids, at.id)
    KeptRunKind.Later -> startLaterRun(ids, at.id)
  }
}

private fun List<TabState>.ids() = map { it.id }

private val QueueFilter.runKind: KeptRunKind
  get() = when (this) {
    QueueFilter.Kept -> KeptRunKind.Kept
    QueueFilter.All, QueueFilter.Unseen -> KeptRunKind.Unseen
    QueueFilter.Later -> KeptRunKind.Later
  }

internal val QueueFilter.postsWord: String get() = runKind.name.lowercase()

internal fun QueueFilter.goThroughLabel(count: Int): String =
  if (this == QueueFilter.All) goThroughNamed(count) else "Go through ${grouped(count)}"

internal fun QueueFilter.goThroughNamed(count: Int): String = "Go through $postsWord · ${grouped(count)}"

internal fun QueueFilter.goThroughSpoken(count: Int): String =
  "Go through $count $postsWord ${if (count == 1) "post" else "posts"}"
