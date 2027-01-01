package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
  scroll: WallScroll,
  rows: List<WallRow>,
  columns: WallColumns,
  width: Dp,
  count: Int,
  blurAdult: Boolean,
  onDragStart: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val density = LocalDensity.current
  val height = remember { ScrubberHeight() }
  val scrubbed = remember(scroll, rows, columns, width, density) {
    val track = with(density) {
      val tile = (width - WALL_START - WALL_END - WALL_GAP * (columns.count - 1)) / columns.count
      WallTrack(rows, (WALL_LINE_HEIGHT + WALL_GAP).toPx(), (tile + WALL_GAP).toPx())
    }
    ScrubbedWall(scroll, track, height)
  }
  Scrubber(scrubbed, modifier, height, onDragStart) { PartBubble(scrubbed.topPart, count, blurAdult) }
}

internal class WallTrack(private val rows: List<WallRow>, leastLineHeight: Float, tileHeight: Float) {
  class Place(val item: Int, val offset: Float)

  private val tops: List<Float> = rows.runningFold(0f) { top, row ->
    top + if (row.isALine) leastLineHeight else tileHeight
  }

  val height: Float get() = tops.last()

  val currentCentre: Float? = rows.indexOfFirst { it.current }.takeIf { it >= 0 }?.let { (tops[it] + tops[it + 1]) / 2 }

  fun topOf(item: Int): Float = tops[rowOf(item)]

  fun partOf(item: Int): WallPart = rows[rowOf(item)].part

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

private class ScrubbedWall(
  private val scroll: WallScroll,
  private val track: WallTrack,
  private val viewport: ScrubberHeight,
) : Scrubbed {
  private val range: Float get() = track.range(viewport.px)

  override val isLong: Boolean get() = track.height > viewport.px * SCREENS

  override val fraction by derivedStateOf {
    val grid = scroll.grid
    val isAtEnd = grid.layoutInfo.visibleItemsInfo.isNotEmpty() && !grid.canScrollForward
    if (isAtEnd) return@derivedStateOf 1f
    ((track.topOf(grid.firstVisibleItemIndex) + grid.firstVisibleItemScrollOffset) / range).coerceIn(0f, 1f)
  }

  override val mark: Float?
    get() = track.currentCentre?.let { ((it - viewport.px / 2f) / range).coerceIn(0f, 1f) }

  val topPart: WallPart by derivedStateOf { track.partOf(scroll.grid.firstVisibleItemIndex) }

  override fun scrollTo(fraction: Float) {
    val place = track.placeAt(fraction, viewport.px)
    scroll.jumpTo(place.item, place.offset.roundToInt())
  }
}

@Composable
private fun PartBubble(part: WallPart, count: Int, blurAdult: Boolean) {
  val colors = MaterialTheme.colorScheme
  val place = part.divider?.number?.let { "${grouped(it)} of ${grouped(count)}" }
  val figures = listOfNotNull(place, part.divider?.listed)
  PictureAndWords(
    Modifier
      .shadow(6.dp, BUBBLE_SHAPE)
      .background(colors.inverseSurface, BUBBLE_SHAPE)
      .widthIn(max = 260.dp)
      .padding(8.dp)
      .padding(end = 8.dp),
    picture = { PartPicture(part, blurAdult) },
  ) {
    Text(
      part.name,
      color = colors.inverseOnSurface,
      overflow = TextOverflow.Ellipsis,
      maxLines = 1,
      style = MaterialTheme.typography.titleMedium,
    )
    if (figures.isNotEmpty()) {
      Text(
        figures.joinToString(" · "),
        color = colors.inverseOnSurface,
        style = MaterialTheme.typography.bodySmall,
      )
    }
  }
}

@Composable
private fun PartPicture(part: WallPart, blurAdult: Boolean) {
  val tile = part.tiles.firstNotNullOfOrNull(WallItem::post)
  if (tile != null) return WallTileThumb(tile, blurAdult, BUBBLE_PICTURE)
  val tab = part.divider?.source?.tab ?: return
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
