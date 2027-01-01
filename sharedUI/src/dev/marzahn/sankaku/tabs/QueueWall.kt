package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.marzahn.sankaku.PlatformBackHandler
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.shell.MenuBadge
import dev.marzahn.sankaku.ui.components.LARGE_FONT_SCALE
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
) {
  val dismiss = {
    onInteract()
    onDismiss()
  }
  PlatformBackHandler(!leaving, dismiss)
  val gOnly by privacy.gOnly.collectAsStateWithLifecycle()
  val wall = heldWhile(leaving, rememberWall(controller, posts, seen, previews, gOnly))
  val blurAdult = heldWhile(leaving, gOnly || !interacted)
  val largeFont = LocalDensity.current.fontScale > LARGE_FONT_SCALE
  QueuePageFrame(leaving, onInteract) {
    val columns = wallColumns(maxWidth, largeFont)
    val grid = rememberLazyGridState(remember { openingItem(wall.blocks, columns) })
    OnFirstScroll(grid, onInteract)
    Column(Modifier.fillMaxSize()) {
      QueueWallHeader(wall.count.takeUnless { largeFont }, wall.wayBack, blurAdult, dismiss, onMenu, menuBadge)
      LazyVerticalGrid(
        GridCells.Fixed(columns),
        Modifier.weight(1f).testTag(QUEUE_WALL_TAG).reportTop(onListTop),
        grid,
        PaddingValues(start = WALL_START, end = WALL_END, bottom = WALL_END),
        verticalArrangement = Arrangement.spacedBy(WALL_GAP),
        horizontalArrangement = Arrangement.spacedBy(WALL_GAP),
      ) {
        val show = { tab: TabState ->
          controller.endKeptRun()
          controller.showAtStart(tab.id)
          dismiss()
        }
        val showFind = { find: WallFind ->
          controller.showFind(find, wall.blocks, wall.run)
          dismiss()
        }
        for (block in wall.blocks) {
          stickyHeader(block.divider.key, WallDivider::class) { QueueWallDivider(block.divider, largeFont, show) }
          items(
            block.tiles,
            key = { it.key },
            span = { GridItemSpan(if (largeFont && it is WallSearchToCome) maxLineSpan else 1) },
            contentType = { it::class },
          ) {
            when (it) {
              is WallTile -> QueueWallTile(it, blurAdult, show)
              is WallFoundPost -> QueueWallFoundPost(it, blurAdult) { showFind(it) }
              is WallSearchToCome -> QueueWallSearchToCome(it, largeFont) { showFind(it) }
            }
          }
        }
      }
    }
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

private fun wallColumns(width: Dp, largeFont: Boolean): Int {
  val tile = if (largeFont) 112.dp else 80.dp
  return ((width - WALL_START - WALL_END + WALL_GAP) / (tile + WALL_GAP)).toInt().coerceAtLeast(1)
}

internal val WALL_START = 12.dp
internal val WALL_END = 16.dp
private val WALL_GAP = 4.dp

internal const val QUEUE_WALL_TAG = "queue wall"
