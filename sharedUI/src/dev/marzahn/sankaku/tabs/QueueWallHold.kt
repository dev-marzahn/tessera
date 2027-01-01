package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.google.fonts.icons.close
import com.google.fonts.icons.visibility
import dev.marzahn.sankaku.ui.components.CLOSE_LABEL
import dev.marzahn.sankaku.ui.components.LeavingSheet
import dev.marzahn.sankaku.ui.theme.color

internal class WallEntry(
  val label: String,
  val icon: ImageVector,
  val spoken: String = label,
  val choose: () -> Unit,
)

internal class WallHold(
  val tab: TabState,
  val line: QueueSubtitle,
  val entries: List<WallEntry>,
  val picture: @Composable () -> Unit,
)

@Stable
internal class WallActions(
  private val controller: TabsController,
  private val announce: (String) -> Unit,
  val onShow: (TabState) -> Unit,
  val onShowFind: (WallFind) -> Unit,
  val onClose: (TabState) -> Unit,
) {
  var held: WallHold? by mutableStateOf(null)

  fun canClose(source: WallSource): Boolean = controller.canClose(source.tab)

  fun holdOf(tile: WallTile, blurAdult: Boolean): WallHold {
    val markUnseen = WallEntry(MARK_UNSEEN, visibility) { controller.markUnseen(tile.tab, announce) }
    val entries = listOfNotNull(markUnseen.takeIf { tile.mark != WallMark.None }, closeEntry(tile.tab))
    return WallHold(tile.tab, tile.line, entries) { WallTileThumb(tile, blurAdult, SHEET_PICTURE) }
  }

  fun holdOf(source: WallSource): WallHold {
    val entries = listOfNotNull(closeEntry(source.tab).takeIf { canClose(source) })
    return WallHold(source.tab, source.line, entries) { source.tagType?.let { TagDot(it.color) } }
  }

  private fun closeEntry(tab: TabState) =
    WallEntry(CLOSE_LABEL, close, spoken = closeLabel(tab, controller.keptPostsOf(tab))) { onClose(tab) }
}

@Composable
internal fun Modifier.wallItem(hold: WallHold, actions: WallActions, onShow: () -> Unit): Modifier =
  combinedClickable(
    onClickLabel = "Show",
    onLongClickLabel = "More",
    onLongClick = { actions.held = hold },
    onClick = onShow,
  ).semantics {
    customActions = hold.entries.map { CustomAccessibilityAction(it.spoken) { it.choose(); true } }
  }

@Composable
internal fun WallHoldSheet(actions: WallActions) {
  val hold = actions.held ?: return
  val title = hold.tab.title
  LeavingSheet(onDismiss = { actions.held = null }, Modifier.semantics { paneTitle = title }) {
    PictureAndWords(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), hold.picture) {
      Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
      QueueSubtitleText(hold.line, maxLines = Int.MAX_VALUE)
    }
    for (entry in hold.entries) SheetEntry(entry) { leaveThen(entry.choose) }
  }
}

@Composable
private fun SheetEntry(entry: WallEntry, onChoose: () -> Unit) {
  Row(
    Modifier
      .fillMaxWidth()
      .clickable(role = Role.Button, onClick = onChoose)
      .heightIn(min = 52.dp)
      .padding(horizontal = 20.dp),
    Arrangement.spacedBy(16.dp),
    Alignment.CenterVertically,
  ) {
    Icon(entry.icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(entry.label, style = MaterialTheme.typography.bodyLarge)
  }
}

private val SHEET_PICTURE = 72.dp
