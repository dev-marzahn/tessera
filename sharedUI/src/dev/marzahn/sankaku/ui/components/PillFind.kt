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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measured
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import kotlin.math.min

data class PillFind(val place: String?, val depth: Int, val isBaseNext: Boolean = false)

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
internal fun PillFigures(figures: String, lead: String = "") = Text(
  buildAnnotatedString {
    withStyle(SpanStyle(fontWeight = PillSourceWeight)) { append(lead) }
    append(figures)
  },
  style = PillCountStyle,
  color = MaterialTheme.colorScheme.onPrimaryContainer,
  maxLines = 1,
  softWrap = false,
  overflow = TextOverflow.Ellipsis,
)

private val NextLeavesThePill: AlignmentLine = HorizontalAlignmentLine(::min)

internal val Measured.holdsNext: Boolean get() = this[NextLeavesThePill] == AlignmentLine.Unspecified

private val LayoutCoordinates.holdsNext: Boolean get() = this[NextLeavesThePill] == AlignmentLine.Unspecified

@Stable
class PillAsLaidOut {
  var holdsNext: Boolean? by mutableStateOf(null)
    internal set
}

@Composable
internal fun FindAndBaseWhereTheyFit(
  find: PillFind,
  laidOut: PillAsLaidOut,
  modifier: Modifier,
  base: @Composable RowScope.() -> Unit,
) {
  val line = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.45f)
  val gap = Arrangement.spacedBy(8.dp)
  Layout(
    contents = listOf(
      { if (find.place != null) PillFigures(find.place) },
      { if (find.place != null) Box(Modifier.size(width = 1.dp, height = 18.dp).background(line)) },
      { Row(horizontalArrangement = gap, verticalAlignment = Alignment.CenterVertically, content = base) },
    ),
    modifier = modifier.onGloballyPositioned {
      if (find.isBaseNext) laidOut.holdsNext = it.holdsNext
    },
  ) { (places, lines, bases), constraints ->
    val findParts = (places + lines).map { it.measure(Constraints()) }
    val baseStart = findParts.sumOf { it.width + gap.spacing.roundToPx() }
    val fits = baseStart + bases.single().maxIntrinsicWidth(constraints.maxHeight) <= constraints.maxWidth
    val shown = when {
      fits -> findParts + bases.single().measure(constraints.offset(horizontal = -baseStart))
      find.isBaseNext -> findParts.take(places.size)
      else -> listOf(bases.single().measure(constraints))
    }
    val height = shown.maxOfOrNull { it.height } ?: 0
    val width = shown.sumOf { it.width } + gap.spacing.roundToPx() * (shown.size - 1).coerceAtLeast(0)
    val leaves = if (find.isBaseNext && !fits) mapOf(NextLeavesThePill to 0) else emptyMap()
    layout(width, height, alignmentLines = leaves) {
      var x = 0
      for (part in shown) {
        part.placeRelative(x, (height - part.height) / 2)
        x += part.width + gap.spacing.roundToPx()
      }
    }
  }
}
