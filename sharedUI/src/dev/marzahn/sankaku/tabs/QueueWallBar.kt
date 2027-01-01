package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.google.fonts.icons.check
import com.google.fonts.icons.expand_more
import com.google.fonts.icons.play_arrow_filled
import com.google.fonts.icons.search
import dev.marzahn.sankaku.ui.components.PrimaryIconButton

@Composable
internal fun QueueWallBar(
  posts: WallPosts,
  largeFont: Boolean,
  onFind: (() -> Unit)?,
  onFilter: (QueueFilter) -> Unit,
  onGoThrough: (TabState) -> Unit,
) {
  var choosing by remember { mutableStateOf(false) }
  BesideOrUnder(
    under = largeFont,
    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
    first = {
      Row(Modifier, Arrangement.spacedBy(BAR_GAP), Alignment.CenterVertically) {
        onFind?.let { FindButton(it) }
        FilterButton(posts.filter) { choosing = true }
      }
    },
    second = { GoThroughButton(posts, posts.filter::goThroughLabel, onGoThrough) },
  )
  if (choosing) {
    FilterSheet(posts, onFilter, onDismiss = { choosing = false }) {
      choosing = false
      onGoThrough(it)
    }
  }
}

@Composable
private fun BesideOrUnder(
  under: Boolean,
  modifier: Modifier,
  first: @Composable () -> Unit,
  second: @Composable () -> Unit,
) {
  Layout(listOf(first, second), modifier) { (firsts, seconds), constraints ->
    val gap = BAR_GAP.roundToPx()
    val lead = firsts.single().measure(constraints.copy(minWidth = 0, minHeight = 0))
    val button = seconds.singleOrNull() ?: return@Layout layout(constraints.maxWidth, lead.height) { lead.place(0, 0) }
    val beside = constraints.maxWidth - lead.width - gap
    val isUnder = under || button.maxIntrinsicWidth(Constraints.Infinity) > beside
    val placed = button.measure(Constraints.fixedWidth(if (isUnder) constraints.maxWidth else beside))
    val height = if (isUnder) lead.height + gap + placed.height else maxOf(lead.height, placed.height)
    layout(constraints.maxWidth, height) {
      if (isUnder) {
        lead.placeRelative(0, 0)
        placed.placeRelative(0, lead.height + gap)
      } else {
        lead.placeRelative(0, (height - lead.height) / 2)
        placed.placeRelative(lead.width + gap, (height - placed.height) / 2)
      }
    }
  }
}

@Composable
private fun FindButton(onClick: () -> Unit) {
  FilledIconButton(
    onClick,
    Modifier.size(BAR_HEIGHT),
    colors = IconButtonDefaults.filledIconButtonColors(
      containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
      contentColor = MaterialTheme.colorScheme.onSurface,
    ),
  ) { Icon(search, contentDescription = "Find in queue") }
}

@Composable
private fun FilterButton(filter: QueueFilter, onClick: () -> Unit) {
  FilledTonalButton(
    onClick,
    Modifier.heightIn(min = BAR_HEIGHT).semantics { contentDescription = "Filter, ${filter.name}" },
  ) {
    Text(filter.name)
    Icon(expand_more, contentDescription = null, Modifier.padding(start = 4.dp).size(20.dp))
  }
}

@Composable
private fun GoThroughButton(posts: WallPosts, label: (Int) -> String, onGoThrough: (TabState) -> Unit) {
  val count = posts.toGoThrough(posts.filter).size
  if (count == 0) return
  val start = posts.start()
  PrimaryIconButton(
    label(count),
    play_arrow_filled,
    onClick = { start?.let(onGoThrough) },
    Modifier
      .fillMaxWidth()
      .heightIn(min = BAR_HEIGHT)
      .semantics { contentDescription = posts.filter.goThroughSpoken(count) },
    enabled = start != null,
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterSheet(
  posts: WallPosts,
  onFilter: (QueueFilter) -> Unit,
  onDismiss: () -> Unit,
  onGoThrough: (TabState) -> Unit,
) {
  ModalBottomSheet(
    onDismiss,
    sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
  ) {
    Column(
      Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
      Arrangement.spacedBy(8.dp),
    ) {
      Text("Show", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        QueueFilter.entries.forEach { choice ->
          val isChosen = choice == posts.filter
          FilterChip(
            isChosen,
            onClick = { onFilter(choice) },
            label = { Text(choiceLabel(choice, posts)) },
            leadingIcon = if (isChosen) ({ Icon(check, contentDescription = null, Modifier.size(18.dp)) }) else null,
            shape = CircleShape,
          )
        }
      }
      GoThroughButton(posts, posts.filter::goThroughNamed, onGoThrough)
    }
  }
}

private fun choiceLabel(choice: QueueFilter, posts: WallPosts): String =
  if (choice == QueueFilter.All) choice.name else "${choice.name} · ${grouped(posts.toGoThrough(choice).size)}"

private val BAR_GAP = 8.dp
private val BAR_HEIGHT = 52.dp
