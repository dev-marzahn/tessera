package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.marzahn.sankaku.PlatformBackHandler
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.shell.MenuBadge
import dev.marzahn.sankaku.ui.UserGestures
import dev.marzahn.sankaku.ui.components.LARGE_FONT_SCALE
import dev.marzahn.sankaku.ui.components.LiveAnnouncement
import org.koin.compose.koinInject

@Composable
fun QueueWall(
  leaving: Boolean,
  onDismiss: () -> Unit,
  interacted: Boolean,
  onInteract: () -> Unit,
  onListTop: (Dp) -> Unit,
  onMenu: () -> Unit,
  menuBadge: MenuBadge,
  controller: TabsController = koinInject(),
  privacy: PrivacySettings = koinInject(),
  posts: TabPosts = koinInject(),
  previews: SourcePreviews = koinInject(),
  seen: SeenStore = koinInject(),
  undo: ClosedTabUndo = koinInject(),
  gestures: UserGestures = koinInject(),
) {
  val dismiss = {
    onInteract()
    onDismiss()
  }
  PlatformBackHandler(!leaving, dismiss)
  val gOnly by privacy.gOnly.collectAsStateWithLifecycle()
  val wall = heldWhile(leaving) { rememberWall(controller, posts, seen, previews, gOnly) }
  val blurAdult = heldWhile(leaving) { gOnly || !interacted }
  val largeFont = LocalDensity.current.fontScale > LARGE_FONT_SCALE
  QueuePageFrame(leaving, onInteract) {
    val frameWidth = maxWidth
    val columns = wallColumns(frameWidth, largeFont)
    val scroll = rememberSaveable(saver = WallScroll.Saver) { WallScroll(openingItem(wall.blocks, columns)) }
    OnFirstScroll(scroll.grid, onInteract)
    PicturesBackInMemory(scroll.grid, wall.blocks)
    val active by controller.active.collectAsStateWithLifecycle()
    var announcement by rememberPassingAnnouncement()
    val closing = remember(undo, scroll) { WallClosing(undo, scroll) }
    val actions = rememberWallActions(controller, closing, wall, { announcement = it }, onInteract, onLeave = dismiss)
    Column(Modifier.fillMaxSize()) {
      QueueWallHeader(wall.count.takeUnless { largeFont }, wall.wayBack, blurAdult, dismiss, onMenu, menuBadge)
      Box(Modifier.weight(1f)) {
        LazyVerticalGrid(
          GridCells.Fixed(columns.count),
          Modifier
            .fillMaxSize()
            .testTag(QUEUE_WALL_TAG)
            .reportTop(onListTop)
            .onSizeChanged { scroll.viewport = it.height },
          scroll.grid,
          PaddingValues(start = WALL_START, end = WALL_END, bottom = WALL_END),
          verticalArrangement = Arrangement.spacedBy(WALL_GAP),
          horizontalArrangement = Arrangement.spacedBy(WALL_GAP),
        ) {
          for (block in wall.blocks) wallBlock(block, active, blurAdult, columns, actions)
        }
        WallScrubber(
          scroll,
          wall.blocks,
          columns,
          frameWidth,
          wall.count,
          blurAdult,
          onDragStart = closing::endLine,
          Modifier.matchParentSize(),
        )
        WallUndoLine(undo, closing, scroll, gestures)
      }
    }
    LiveAnnouncement(announcement)
    WallHoldSheet(actions)
  }
}

private fun LazyGridScope.wallBlock(
  block: WallBlock,
  active: TabId,
  blurAdult: Boolean,
  columns: WallColumns,
  actions: WallActions,
) {
  stickyHeader(block.divider.key, WallDivider::class) {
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
      is WallTile -> QueueWallTile(it, blurAdult, sharing, actions, moves) { actions.onShow(it.tab) }
      is WallFoundPost -> QueueWallFindFrame(it.place, moves) {
        QueueWallTile(it.tile, blurAdult, sharing, actions, Modifier) { actions.onShowFind(it) }
      }
      is WallSearchToCome -> QueueWallSearchToCome(it, columns.isALine(it), moves) { actions.onShowFind(it) }
    }
  }
}

@Composable
private fun rememberWallActions(
  controller: TabsController,
  closing: WallClosing,
  wall: Wall,
  announce: (String) -> Unit,
  onInteract: () -> Unit,
  onLeave: () -> Unit,
): WallActions {
  val shown by rememberUpdatedState(wall)
  val say by rememberUpdatedState(announce)
  val interact by rememberUpdatedState(onInteract)
  val leave by rememberUpdatedState(onLeave)
  return remember(controller, closing) {
    WallActions(
      controller,
      announce = { say(it) },
      onShow = {
        controller.endKeptRun()
        controller.showAtStart(it.id)
        leave()
      },
      onShowFind = {
        controller.showFind(it, shown.blocks, shown.run)
        leave()
      },
      onClose = {
        interact()
        closing.close(it)
      },
    )
  }
}

private class Wall(val blocks: List<WallBlock>, val count: Int, val wayBack: WayBack?, val run: ListedRun?)

@Composable
private fun rememberWall(
  controller: TabsController,
  posts: TabPosts,
  seen: SeenStore,
  previews: SourcePreviews,
  gOnly: Boolean,
): Wall {
  val revision by controller.revision.collectAsStateWithLifecycle()
  val tabs by controller.tabs.collectAsStateWithLifecycle()
  val known by posts.rememberOpenPosts(controller, tabs)
  val knownSeen = onceKnown(seen)
  val seenRevision by seen.revision.collectAsStateWithLifecycle()
  val tagNames by controller.tagNamesRevision.collectAsStateWithLifecycle()
  val auth by previews.auth.collectAsStateWithLifecycle()
  val active by controller.active.collectAsStateWithLifecycle()
  return remember(tabs, active, revision, tagNames, auth, known, knownSeen, seenRevision, gOnly) {
    Snapshot.withoutReadObservation {
      val filter = QueueFilter.All
      val path = controller.moves.pathNow
      val listing = queueListing(
        tabs, emptyList(), inline = null, query = null, gOnly, filter,
        seen = knownSeen, known = known, staysListed = path?.staysListed().orEmpty(),
      )
      val facts = WallFacts(active, known, knownSeen, { previews.shown(it, gOnly)?.size }, controller.tagType)
      val current = tabs.firstOrNull { it.id == active }
      Wall(
        blocks = queueWall(listing, filter, facts, path?.let { WallFinds(it, controller.queueIndex()) }),
        count = listing.counted,
        wayBack = current?.let { WayBack(it, known.postOf(it)) },
        run = listing.runOf(filter),
      )
    }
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
