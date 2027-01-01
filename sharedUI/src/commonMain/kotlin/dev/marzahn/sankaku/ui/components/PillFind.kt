package dev.marzahn.sankaku.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset

data class PillFind(val place: String?, val depth: Int)

@Composable
internal fun DepthBadge(depth: Int, modifier: Modifier) {
  val colors = MaterialTheme.colorScheme
  val sizeAtAnyFont = with(LocalDensity.current) { 10.5.dp.toSp() }
  Box(modifier.size(15.dp).background(colors.primary, CircleShape), contentAlignment = Alignment.Center) {
    Text(
      "$depth",
      color = colors.onPrimary,
      style = PillCountStyle.copy(fontSize = sizeAtAnyFont, lineHeight = sizeAtAnyFont, fontWeight = FontWeight.Bold),
    )
  }
}

@Composable
internal fun PillFigures(figures: String) = Text(
  figures,
  style = PillCountStyle,
  color = MaterialTheme.colorScheme.onPrimaryContainer,
  maxLines = 1,
  softWrap = false,
  overflow = TextOverflow.Ellipsis,
)

@Composable
internal fun FindPlaceWhereItFits(place: String, modifier: Modifier, waiting: @Composable RowScope.() -> Unit) {
  val line = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.45f)
  val gap = Arrangement.spacedBy(8.dp)
  Layout(
    contents = listOf(
      {
        Row(horizontalArrangement = gap, verticalAlignment = Alignment.CenterVertically) {
          PillFigures(place)
          Box(Modifier.size(width = 1.dp, height = 18.dp).background(line))
        }
      },
      { Row(horizontalArrangement = gap, verticalAlignment = Alignment.CenterVertically, content = waiting) },
    ),
    modifier = modifier,
  ) { (places, waitings), constraints ->
    val first = places.single().measure(Constraints())
    val start = first.width + gap.spacing.roundToPx()
    val fits = start + waitings.single().maxIntrinsicWidth(constraints.maxHeight) <= constraints.maxWidth
    val waits = waitings.single().measure(if (fits) constraints.offset(horizontal = -start) else constraints)
    val height = maxOf(first.height, waits.height)
    layout(waits.width + if (fits) start else 0, height) {
      if (fits) first.placeRelative(0, (height - first.height) / 2)
      waits.placeRelative(if (fits) start else 0, (height - waits.height) / 2)
    }
  }
}
