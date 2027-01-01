package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.marzahn.sankaku.ui.theme.color

@Composable
internal fun QueueWallDivider(
  divider: WallDivider,
  largeFont: Boolean,
  actions: WallActions,
  modifier: Modifier,
) {
  val ground = modifier.groundToTheEdges(MaterialTheme.colorScheme.surfaceContainerLow)
  val source = divider.source
  if (source == null) {
    DividerFace(divider, largeFont, ground)
  } else {
    SwipeToCloseRow(actions.canClose(source), onClose = { actions.onClose(source.tab) }, ground) {
      val opens = Modifier.wallItem(actions.holdOf(source), actions) { actions.onShow(source.tab) }
      DividerFace(divider, largeFont, opens)
    }
  }
}

@Composable
private fun DividerFace(divider: WallDivider, largeFont: Boolean, modifier: Modifier) {
  val colors = MaterialTheme.colorScheme
  val source = divider.source
  Box(
    Modifier
      .fillMaxWidth()
      .heightIn(min = WALL_LINE_HEIGHT)
      .groundToTheEdges(if (source?.current == true) colors.secondaryContainer else colors.surfaceContainerLow)
      .then(modifier)
      .semantics(mergeDescendants = true) { heading() },
    contentAlignment = Alignment.CenterStart,
  ) {
    if (largeFont) {
      FlowRow(
        itemVerticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(vertical = 6.dp),
      ) {
        DividerTitle(divider, maxLines = Int.MAX_VALUE)
        DividerCounts(divider)
      }
    } else {
      Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        DividerTitle(divider, maxLines = 1, Modifier.weight(1f))
        DividerCounts(divider)
      }
    }
    DividerProgress(source?.progress ?: 0f, Modifier.align(Alignment.BottomStart))
  }
}

private fun Modifier.groundToTheEdges(color: Color) = drawBehind {
  val start = WALL_START.toPx()
  drawRect(color, Offset(-start, 0f), Size(start + size.width + WALL_END.toPx(), size.height))
}

@Composable
private fun DividerTitle(divider: WallDivider, maxLines: Int, modifier: Modifier = Modifier) {
  Row(modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
    divider.source?.tagType?.let { TagDot(it.color) }
    Text(
      divider.title,
      Modifier.weight(1f, fill = false),
      overflow = TextOverflow.Ellipsis,
      maxLines = maxLines,
      style = MaterialTheme.typography.labelLarge,
    )
    if (divider.source?.isNew == true) NewLabel()
  }
}

@Composable
private fun DividerCounts(divider: WallDivider) {
  if (divider.counts.isEmpty()) return
  Text(
    divider.counts.joinToString(" · "),
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    style = MaterialTheme.typography.bodySmall,
  )
}

@Composable
private fun DividerProgress(fraction: Float, modifier: Modifier) {
  val line = modifier.height(2.dp)
  Box(line.fillMaxWidth().background(MaterialTheme.colorScheme.outlineVariant))
  Box(line.fillMaxWidth(fraction).background(MaterialTheme.colorScheme.primary).testTag(PROGRESS_TAG))
}
