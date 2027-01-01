package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun WallScrubber(
  grid: LazyGridState,
  wall: List<WallBlock>,
  columns: WallColumns,
  width: Dp,
  count: Int,
  blurAdult: Boolean,
  onDragStart: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val density = LocalDensity.current
  val scrubbed = remember(grid, wall, columns, width, density) {
    val track = with(density) {
      val tile = (width - WALL_START - WALL_END - WALL_GAP * (columns.count - 1)) / columns.count
      WallTrack(wallRows(wall, columns), (WALL_LINE_HEIGHT + WALL_GAP).toPx(), (tile + WALL_GAP).toPx())
    }
    ScrubbedWall(grid, track)
  }
  Scrubber(scrubbed, modifier, onDragStart) { BlockBubble(scrubbed.topBlock, count, blurAdult) }
}

internal class WallTrack(private val rows: List<WallRow>, leastLineHeight: Float, tileHeight: Float) {
  class Place(val item: Int, val offset: Float)

  private val tops: List<Float> = rows.runningFold(0f) { top, row ->
    top + if (row.isALine) leastLineHeight else tileHeight
  }

  val height: Float get() = tops.last()

  val currentCentre: Float? = rows.indexOfFirst { it.current }.takeIf { it >= 0 }?.let { (tops[it] + tops[it + 1]) / 2 }

  fun topOf(item: Int): Float = tops[rowOf(item)]

  fun blockOf(item: Int): WallBlock = rows[rowOf(item)].block

  fun placeAt(fraction: Float, viewport: Int): Place {
    if (fraction >= 1f) return Place(rows.last().firstItem, offset = 0f)
    val y = fraction * range(viewport)
    val row = rowFound(tops.binarySearch(y))
    return Place(rows[row].firstItem, y - tops[row])
  }

  fun range(viewport: Int): Float = (height - viewport).coerceAtLeast(1f)

  private fun rowOf(item: Int): Int = rowFound(rows.binarySearchBy(item) { it.firstItem })

  private fun rowFound(search: Int): Int {
    val lastBefore = if (search >= 0) search else -search - 2
    return lastBefore.coerceIn(rows.indices)
  }
}

private class ScrubbedWall(private val grid: LazyGridState, private val track: WallTrack) : Scrubbed {
  private val viewport by derivedStateOf { grid.layoutInfo.viewportSize.height }
  private val range: Float get() = track.range(viewport)

  override val isLong: Boolean get() = track.height > viewport * SCREENS

  override val fraction by derivedStateOf {
    if (!grid.canScrollForward) return@derivedStateOf 1f
    ((track.topOf(grid.firstVisibleItemIndex) + grid.firstVisibleItemScrollOffset) / range).coerceIn(0f, 1f)
  }

  override val mark: Float?
    get() = track.currentCentre?.let { ((it - viewport / 2f) / range).coerceIn(0f, 1f) }

  val topBlock: WallBlock by derivedStateOf { track.blockOf(grid.firstVisibleItemIndex) }

  override fun scrollTo(fraction: Float) {
    val place = track.placeAt(fraction, viewport)
    grid.requestScrollToItem(place.item, place.offset.roundToInt())
  }
}

@Composable
private fun BlockBubble(block: WallBlock, count: Int, blurAdult: Boolean) {
  val colors = MaterialTheme.colorScheme
  val divider = block.divider
  val place = divider.number?.let { "${grouped(it)} of ${grouped(count)}" }
  PictureAndWords(
    Modifier
      .shadow(6.dp, BUBBLE_SHAPE)
      .background(colors.inverseSurface, BUBBLE_SHAPE)
      .widthIn(max = 260.dp)
      .padding(8.dp)
      .padding(end = 8.dp),
    picture = { BlockPicture(block, blurAdult) },
  ) {
    Text(
      divider.title,
      color = colors.inverseOnSurface,
      overflow = TextOverflow.Ellipsis,
      maxLines = 1,
      style = MaterialTheme.typography.titleMedium,
    )
    Text(
      listOfNotNull(place, divider.listed).joinToString(" · "),
      color = colors.inverseOnSurface,
      style = MaterialTheme.typography.bodySmall,
    )
  }
}

@Composable
private fun BlockPicture(block: WallBlock, blurAdult: Boolean) {
  val tile = block.tiles.firstNotNullOfOrNull(WallItem::post)
  if (tile != null) return WallTileThumb(tile, blurAdult, BUBBLE_PICTURE)
  val tab = block.divider.source?.tab ?: return
  val preview = tab.preview?.thumbs?.firstOrNull()
  WallThumb(tab, preview?.image, blurred = blurAdult && preview?.isAdult == true, Modifier.size(BUBBLE_PICTURE))
}

private val WallItem.post: WallTile?
  get() = when (this) {
    is WallTile -> this
    is WallFoundPost -> tile
    is WallSearchToCome -> null
  }

private val BUBBLE_SHAPE = RoundedCornerShape(16.dp)
private val BUBBLE_PICTURE = 52.dp
