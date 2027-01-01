package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.fonts.icons.subdirectory_arrow_right

@Composable
internal fun QueueWallFindFrame(place: FindPlace, modifier: Modifier, tile: @Composable () -> Unit) {
  Box(modifier.dashedFrame(MaterialTheme.colorScheme.primary)) {
    tile()
    Box(Modifier.padding(6.dp).clearAndSetSemantics {}) { FindNumber(place) }
  }
}

@Composable
internal fun QueueWallSearchToCome(
  find: WallSearchToCome,
  wholeLine: Boolean,
  modifier: Modifier,
  onShow: () -> Unit,
) {
  val tile = modifier
    .dashedFrame(MaterialTheme.colorScheme.primary)
    .clip(WALL_PICTURE_SHAPE)
    .clickable(onClickLabel = "Show", onClick = onShow)
    .clearAndSetSemantics { contentDescription = find.spoken }
  if (wholeLine) {
    Row(
      tile.fillMaxWidth().heightIn(min = WALL_LINE_HEIGHT).padding(8.dp),
      Arrangement.spacedBy(8.dp),
      Alignment.CenterVertically,
    ) {
      FindNumber(find.place)
      Text(find.tab.title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
      SearchWord()
    }
  } else {
    Column(tile.aspectRatio(1f).padding(6.dp), Arrangement.SpaceBetween) {
      FindNumber(find.place)
      Text(
        find.tab.title,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.labelMedium,
      )
      SearchWord()
    }
  }
}

@Composable
private fun SearchWord() {
  Text("search", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
}

@Composable
private fun FindNumber(place: FindPlace) {
  val colors = MaterialTheme.colorScheme
  Row(
    Modifier.background(colors.primary, CircleShape).padding(start = 4.dp, end = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    repeat(if (place.onAFind) 2 else 1) {
      Icon(subdirectory_arrow_right, contentDescription = null, Modifier.size(12.dp), colors.onPrimary)
    }
    Text(grouped(place.number), color = colors.onPrimary, style = MaterialTheme.typography.labelMedium)
  }
}

private fun Modifier.dashedFrame(color: Color) = drawWithContent {
  drawContent()
  val width = 2.dp.toPx()
  drawRoundRect(
    color,
    topLeft = Offset(width / 2, width / 2),
    size = Size(size.width - width, size.height - width),
    cornerRadius = CornerRadius(12.dp.toPx() - width / 2),
    style = Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
  )
}
