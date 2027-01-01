package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import dev.marzahn.sankaku.shell.MenuBadge
import dev.marzahn.sankaku.shell.MenuButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

@Composable
internal fun QueuePageFrame(
  leaving: Boolean,
  onInteract: () -> Unit,
  content: @Composable BoxWithConstraintsScope.() -> Unit,
) {
  val interact by rememberUpdatedState(onInteract)
  BoxWithConstraints(
    Modifier
      .fillMaxSize()
      .background(MaterialTheme.colorScheme.surfaceContainerLow)
      .pointerInput(Unit) {
        awaitEachGesture {
          awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
          interact()
        }
      }
      .pointerInput(Unit) { detectTapGestures {} }
      .windowInsetsPadding(WindowInsets.safeDrawing),
  ) {
    content()
    if (leaving) {
      Box(
        Modifier.matchParentSize().pointerInput(Unit) {
          awaitPointerEventScope {
            while (true) awaitPointerEvent().changes.forEach { it.consume() }
          }
        },
      )
    }
  }
}

@Composable
internal fun rememberPassingAnnouncement(): MutableState<String> {
  val announcement = remember { mutableStateOf("") }
  LaunchedEffect(announcement.value) {
    if (announcement.value.isNotEmpty()) {
      delay(ANNOUNCEMENT_MILLIS)
      announcement.value = ""
    }
  }
  return announcement
}

@Composable
internal fun <T> heldWhile(holding: Boolean, live: @Composable () -> T): T {
  val held = remember { mutableListOf<T>() }
  if (holding && held.isNotEmpty()) return held.single()
  val now = live()
  SideEffect {
    held.clear()
    held += now
  }
  return now
}

@Composable
internal fun OnFirstScroll(list: ScrollableState, onScroll: () -> Unit) {
  val scrolled by rememberUpdatedState(onScroll)
  LaunchedEffect(list) {
    snapshotFlow { list.isScrollInProgress }.first { it }
    scrolled()
  }
}

@Composable
internal fun Modifier.reportTop(onTop: (Dp) -> Unit): Modifier {
  val density = LocalDensity.current
  return onPlaced { onTop(with(density) { it.positionInRoot().y.toDp() }) }
}

@Composable
internal fun QueueHeader(
  onMenu: (() -> Unit)?,
  menuBadge: MenuBadge,
  count: Int?,
  actions: @Composable () -> Unit,
) {
  HeaderLayout(
    modifier = Modifier
      .fillMaxWidth()
      .padding(start = if (onMenu != null) 8.dp else 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
    titleIndent = if (onMenu != null) 8.dp else 0.dp,
    lead = {
      if (onMenu != null) {
        Row {
          MenuButton(open = false, badge = menuBadge, onClick = onMenu)
          Spacer(Modifier.width(4.dp))
        }
      }
    },
    title = {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Queue", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        if (count != null) {
          Spacer(Modifier.width(8.dp))
          Text(
            "$count",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { contentDescription = if (count == 1) "1 item" else "$count items" },
          )
        }
      }
    },
    actions = actions,
  )
}

@Composable
private fun HeaderLayout(
  modifier: Modifier,
  titleIndent: Dp,
  lead: @Composable () -> Unit,
  title: @Composable () -> Unit,
  actions: @Composable () -> Unit,
) {
  Layout(listOf(lead, title, { Row(verticalAlignment = Alignment.CenterVertically) { actions() } }), modifier) {
      (leads, titles, actionRows), constraints ->
    val loose = constraints.copy(minWidth = 0, minHeight = 0)
    val leadPlaced = leads.map { it.measure(loose) }
    val actionsPlaced = actionRows.single().measure(loose)
    val leadWidth = leadPlaced.sumOf { it.width }
    val beside = constraints.maxWidth - leadWidth - actionsPlaced.width
    val titleMeasurable = titles.single()
    val oneLine = titleMeasurable.maxIntrinsicWidth(constraints.maxHeight) <= beside
    val titlePlaced = titleMeasurable.measure(
      loose.copy(maxWidth = if (oneLine) beside.coerceAtLeast(0) else constraints.maxWidth),
    )
    val firstLine = maxOf(
      leadPlaced.maxOfOrNull { it.height } ?: 0,
      actionsPlaced.height,
      if (oneLine) titlePlaced.height else 0,
    )
    val height = if (oneLine) firstLine else firstLine + titlePlaced.height
    layout(constraints.maxWidth, constraints.constrainHeight(height)) {
      var x = 0
      leadPlaced.forEach {
        it.placeRelative(x, (firstLine - it.height) / 2)
        x += it.width
      }
      actionsPlaced.placeRelative(constraints.maxWidth - actionsPlaced.width, (firstLine - actionsPlaced.height) / 2)
      if (oneLine) {
        titlePlaced.placeRelative(x, (firstLine - titlePlaced.height) / 2)
      } else {
        titlePlaced.placeRelative(titleIndent.roundToPx(), firstLine)
      }
    }
  }
}

private const val ANNOUNCEMENT_MILLIS = 3_000L

@Composable
internal fun SectionHeading(text: String, modifier: Modifier = Modifier, inset: Dp = 16.dp) {
  Text(
    text,
    style = MaterialTheme.typography.titleSmall,
    modifier = modifier.padding(start = inset, end = inset, top = 16.dp, bottom = 4.dp).semantics { heading() },
  )
}

internal const val ROWS_ABOVE_CURRENT = 2

internal val SIDE_COLUMN_MAX_HEIGHT = 480.dp

internal val SIDE_COLUMN_MIN_WIDTH = 600.dp

internal val SIDE_COLUMN_WIDTH = 300.dp

internal const val SIDE_COLUMN_TAG = "queue side column"
