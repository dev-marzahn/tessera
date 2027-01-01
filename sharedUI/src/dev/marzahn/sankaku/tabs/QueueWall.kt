package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.marzahn.sankaku.PlatformBackHandler
import dev.marzahn.sankaku.auth.AuthState
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.features.settings.ClearEverythingConfirm
import dev.marzahn.sankaku.platformUses24HourClock
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.shell.MenuBadge
import dev.marzahn.sankaku.ui.UserGestures
import dev.marzahn.sankaku.ui.components.LARGE_FONT_SCALE
import dev.marzahn.sankaku.ui.components.LiveAnnouncement
import kotlinx.datetime.TimeZoneContext
import org.koin.compose.koinInject
import kotlin.time.Clock

@Composable
internal fun QueueWall(
  leaving: Boolean,
  onDismiss: () -> Unit,
  interacted: Boolean,
  onInteract: () -> Unit,
  onListTop: (Dp) -> Unit,
  onMenu: () -> Unit,
  menuBadge: MenuBadge,
  filter: QueueFilter,
  onFilter: (QueueFilter) -> Unit,
  onSort: () -> Unit,
  controller: TabsController = koinInject(),
  privacy: PrivacySettings = koinInject(),
  posts: TabPosts = koinInject(),
  previews: SourcePreviews = koinInject(),
  seen: SeenStore = koinInject(),
  clearViewed: ClearViewed = koinInject(),
  undo: ClosedTabUndo = koinInject(),
  gestures: UserGestures = koinInject(),
) {
  val dismiss = {
    onInteract()
    onDismiss()
  }
  PlatformBackHandler(!leaving, dismiss)
  val gOnly by privacy.gOnly.collectAsStateWithLifecycle()
  val page = remember { WallPage() }
  val wall = rememberWall(leaving, controller, posts, seen, previews, gOnly, filter, page.query)
  val choose = { choice: QueueFilter ->
    onFilter(choice)
    page.showListed()
  }
  val blurAdult = heldWhile(leaving, gOnly || !interacted)
  val active by controller.active.collectAsStateWithLifecycle()
  val largeFont = LocalDensity.current.fontScale > LARGE_FONT_SCALE
  var announcement by rememberPassingAnnouncement()
  QueuePageFrame(leaving, onInteract) {
    val onItsSide = maxHeight + keyboardHeight() < SIDE_COLUMN_MAX_HEIGHT && maxWidth >= SIDE_COLUMN_MIN_WIDTH
    val wallWidth = if (onItsSide) maxWidth - SIDE_COLUMN_WIDTH else maxWidth
    val columns = wallColumns(wallWidth, largeFont)
    val rows = remember(wall, columns) { wallRows(wall.parts, columns) }
    val scroll = rememberSaveable(saver = WallScroll.Saver) { WallScroll(openingItem(rows)) }
    OnFirstScroll(scroll.grid, onInteract)
    PicturesBackInMemory(scroll.grid, wall.blocks)
    LaunchedEffect(page.jump) { page.jump?.let { scroll.show(it.to, rows) } }
    val closing = rememberWallClosing(undo, scroll, onInteract)
    val actions = rememberWallActions(controller, undo, closing, wall, { announcement = it }, onLeave = dismiss)
    val menu = {
      actions.menu(
        onSort, clearViewed, onClearEverything = { page.clearingEverything = true },
        onRecentlyClosed = {
          onFilter(QueueFilter.All)
          page.showRecentlyClosed()
        },
      )
    }
    val count = wall.counts.items
    val headerCount = count.takeUnless { largeFont }
    WallLayout(
      onItsSide,
      header = {
        when (val query = page.query) {
          null -> QueueWallHeader(headerCount, wall.wayBack, blurAdult, dismiss, onMenu, menuBadge, menu)
          else -> FindField(query, page::search, onClose = { page.search(null) })
        }
      },
      bar = {
        QueueWallBar(wall.posts, largeFont, page::openSearch.takeIf { page.query == null }, choose, actions::goThrough)
      },
    ) {
      WallGrid(scroll, columns, onListTop) { wallItems(wall.parts, columns, active, blurAdult, actions) }
      WallScrubber(scroll, rows, columns, wallWidth, count, blurAdult, closing::endLine, Modifier.matchParentSize())
      WallUndoLine(undo, closing, scroll, gestures)
    }
    LiveAnnouncement(announcement)
    WallHoldSheet(actions)
  }
  if (page.clearingEverything) ClearEverythingConfirm(onDismiss = { page.clearingEverything = false })
}

private fun LazyGridScope.wallItems(
  parts: List<WallPart>,
  columns: WallColumns,
  active: TabId,
  blurAdult: Boolean,
  actions: WallActions,
) {
  for (part in parts) {
    when (part) {
      is WallBlock -> wallBlock(part, active, blurAdult, columns, actions)
      is WallFoundSource -> wallLine(part) {
        QueueWallDivider(part.divider, columns.largeFont, actions, Modifier.animateItem())
      }
      is WallHeading -> stickyHeader(part.key, part::class) {
        SectionHeading(part.name, Modifier.groundToTheEdges(MaterialTheme.colorScheme.surfaceContainerLow), 0.dp)
      }
      is WallMessage -> wallLine(part) {
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        Text(part.name, Modifier.padding(vertical = 16.dp), muted, style = MaterialTheme.typography.bodyLarge)
      }
      is WallClosed -> wallLine(part) {
        RecentlyClosedRow(part.row, blurAdult, sharing = false, { actions.reopen(part.row.closed) }, inset = 0.dp)
      }
    }
  }
}

private fun LazyGridScope.wallLine(part: WallPart, content: @Composable LazyGridItemScope.() -> Unit) =
  item(part.key, { GridItemSpan(maxLineSpan) }, part::class, content)

private fun LazyGridScope.wallBlock(
  block: WallBlock,
  active: TabId,
  blurAdult: Boolean,
  columns: WallColumns,
  actions: WallActions,
) {
  stickyHeader(block.key, WallFoundSource::class) {
    QueueWallDivider(block.divider, columns.largeFont, actions, Modifier.animateItem())
  }
  items(
    block.tiles,
    key = { it.key },
    span = { GridItemSpan(columns.spanOf(it)) },
    contentType = { it::class },
  ) {
    val sharing = it.tab.id == active
    val moves = Modifier.animateItem()
    when (it) {
      is WallTile -> QueueWallTile(it, blurAdult, sharing, actions, moves) { actions.tap(it.tab) }
      is WallFoundPost -> QueueWallFindFrame(it.place, moves) {
        QueueWallTile(it.tile, blurAdult, sharing, actions, Modifier) { actions.showFind(it) }
      }
      is WallSearchToCome -> QueueWallSearchToCome(it, columns.isALine(it), moves) { actions.showFind(it) }
    }
  }
}

@Composable
private fun rememberWallActions(
  controller: TabsController,
  undo: ClosedTabUndo,
  closing: WallClosing,
  wall: Wall,
  announce: (String) -> Unit,
  onLeave: () -> Unit,
): WallActions {
  val shown by rememberUpdatedState(wall)
  val say by rememberUpdatedState(announce)
  val leave by rememberUpdatedState(onLeave)
  return remember(controller, undo, closing) {
    WallActions(controller, undo, closing, { shown }, announce = { say(it) }, onLeave = { leave() })
  }
}

internal class WallCounts(val items: Int, val newSources: Int, val viewed: Int, val closed: Int)

internal class Wall(
  val posts: WallPosts,
  val parts: List<WallPart>,
  val counts: WallCounts,
  val known: Map<String, TabPost>,
  val wayBack: WayBack?,
  val staysListed: Set<TabId>,
) {
  val blocks: List<WallBlock> = parts.filterIsInstance<WallBlock>()
}

private data class WallQueue(
  val active: TabId,
  val tabs: List<TabState>,
  val revision: Long,
  val tagNames: Long,
  val closed: List<ClosedTab>,
  val known: Map<String, TabPost>,
  val auth: AuthState,
  val seen: SeenStore?,
  val seenRevision: Int,
  val gOnly: Boolean,
  val hours24: Boolean,
) {
  fun facts(controller: TabsController, previews: SourcePreviews): WallFacts {
    val now = Clock.System.now()
    val zone = TimeZoneContext.System.currentTimeZone()
    val size = { tab: TabState -> previews.shown(tab, gOnly)?.size }
    return WallFacts(active, known, seen, size, controller.tagType) { keptTime(it, now, zone, hours24) }
  }
}

private data class WallContent(val queue: WallQueue, val filter: QueueFilter, val query: String?) {
  fun wall(facts: WallFacts, finds: WallFinds?): Wall {
    val known = queue.known
    val staysListed = finds?.staysListed.orEmpty()
    val listing = queueListing(
      queue.tabs, emptyList(), inline = null, query = null, queue.gOnly, filter,
      seen = queue.seen, known = known, staysListed = staysListed,
    )
    val found = WallPosts(listing, filter, query?.takeIf { it.isNotBlank() }, facts)
    val recent = closedRows(queue.closed, queue.gOnly) { known[it.id] }
    val viewed = listing.clearStatus?.count ?: 0
    val current = queue.tabs.firstOrNull { it.id == queue.active }
    return Wall(
      found,
      wallParts(found, queueWall(found, facts, finds), facts, recent),
      WallCounts(listing.counted, listing.newSources, viewed, recent.rows.size),
      known,
      wayBack = current?.let { WayBack(it, known.postOf(it)) },
      staysListed,
    )
  }
}

@Composable
internal fun rememberWall(
  leaving: Boolean,
  controller: TabsController,
  posts: TabPosts,
  seen: SeenStore,
  previews: SourcePreviews,
  gOnly: Boolean,
  filter: QueueFilter,
  query: String?,
): Wall {
  val revision by controller.revision.collectAsStateWithLifecycle()
  val tabs by controller.tabs.collectAsStateWithLifecycle()
  val closed by controller.closed.collectAsStateWithLifecycle()
  val known by posts.rememberOpenPosts(controller, tabs, closed)
  val knownSeen = onceKnown(seen)
  val seenRevision by seen.revision.collectAsStateWithLifecycle()
  val tagNames by controller.tagNamesRevision.collectAsStateWithLifecycle()
  val auth by previews.auth.collectAsStateWithLifecycle()
  val active by controller.active.collectAsStateWithLifecycle()
  val hours24 = platformUses24HourClock()
  val live = WallQueue(
    active, tabs, revision, tagNames, closed, known, auth, knownSeen, seenRevision, gOnly, hours24,
  )
  val content = heldWhile(leaving, WallContent(live, filter, query))
  val (facts, finds) = remember(content.queue) {
    Snapshot.withoutReadObservation {
      val finds = controller.moves.pathNow?.let { WallFinds(it, controller.queueIndex()) }
      content.queue.facts(controller, previews) to finds
    }
  }
  return remember(content) { Snapshot.withoutReadObservation { content.wall(facts, finds) } }
}

@Composable
private fun WallGrid(
  scroll: WallScroll,
  columns: WallColumns,
  onListTop: (Dp) -> Unit,
  items: LazyGridScope.() -> Unit,
) = LazyVerticalGrid(
  GridCells.Fixed(columns.count),
  Modifier.fillMaxSize().testTag(QUEUE_WALL_TAG).reportTop(onListTop),
  scroll.grid,
  PaddingValues(start = WALL_START, end = WALL_END, bottom = WALL_END),
  verticalArrangement = Arrangement.spacedBy(WALL_GAP),
  horizontalArrangement = Arrangement.spacedBy(WALL_GAP),
  content = items,
)

@Composable
private fun WallLayout(
  onItsSide: Boolean,
  header: @Composable () -> Unit,
  bar: @Composable () -> Unit,
  wall: @Composable BoxScope.() -> Unit,
) {
  if (onItsSide) {
    Row(Modifier.fillMaxSize()) {
      Column(Modifier.width(SIDE_COLUMN_WIDTH).fillMaxHeight().testTag(SIDE_COLUMN_TAG)) {
        Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) { header() }
        bar()
      }
      Box(Modifier.weight(1f).fillMaxHeight(), content = wall)
    }
  } else {
    val color = MaterialTheme.colorScheme.surfaceContainer
    val inset = WindowInsets.safeDrawing
    Column(Modifier.fillMaxSize()) {
      header()
      Box(Modifier.weight(1f), content = wall)
      Box(Modifier.drawBehind { drawRect(color, size = size.copy(height = size.height + inset.getBottom(this))) }) {
        bar()
      }
    }
  }
}

@Composable
private fun keyboardHeight(): Dp = with(LocalDensity.current) { WindowInsets.ime.getBottom(this).toDp() }

private enum class WallPlace { Top, Current, RecentlyClosed }

private class WallJump(val to: WallPlace)

private class WallPage {
  var query by mutableStateOf<String?>(null)
    private set

  var jump by mutableStateOf<WallJump?>(null)
    private set

  var clearingEverything by mutableStateOf(false)

  fun openSearch() = search("")

  fun search(text: String?) {
    query = text
    showListed()
  }

  fun showListed() {
    jump = WallJump(if (query.isNullOrBlank()) WallPlace.Current else WallPlace.Top)
  }

  fun showRecentlyClosed() {
    jump = WallJump(WallPlace.RecentlyClosed)
  }
}

private suspend fun WallScroll.show(place: WallPlace, rows: List<WallRow>) {
  when (place) {
    WallPlace.Top -> jumpTo(0)
    WallPlace.Current -> jumpTo(openingItem(rows))
    WallPlace.RecentlyClosed -> recentlyClosedItem(rows)?.let { grid.animateScrollToItem(it) }
  }
}

private fun wallColumns(width: Dp, largeFont: Boolean): WallColumns {
  val tile = if (largeFont) 112.dp else 80.dp
  val count = ((width - WALL_START - WALL_END + WALL_GAP) / (tile + WALL_GAP)).toInt().coerceAtLeast(1)
  return WallColumns(count, largeFont)
}

internal val WALL_START = 12.dp
internal val WALL_END = 16.dp
internal val WALL_GAP = 4.dp
internal val WALL_LINE_HEIGHT = 48.dp

internal const val QUEUE_WALL_TAG = "queue wall"
