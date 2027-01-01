package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.google.fonts.icons.more_vert
import dev.marzahn.sankaku.ui.components.GroupedMenu
import dev.marzahn.sankaku.ui.components.MenuAction
import dev.marzahn.sankaku.ui.components.MenuGroup

internal class QueueMenuEntry(val label: String, val enabled: Boolean = true, val onClick: () -> Unit)

internal fun TabsController.queueMenu(
  known: Map<String, TabPost>,
  closedCount: Int,
  onRecentlyClosed: () -> Unit,
  onClose: (List<TabId>) -> Unit,
  onClearEverything: () -> Unit,
): List<List<QueueMenuEntry>> {
  fun bulkClose(label: String, ids: List<TabId>) =
    QueueMenuEntry("$label (${ids.size})", ids.isNotEmpty()) { onClose(ids) }
  return listOf(
    listOf(QueueMenuEntry("Recently closed ($closedCount)", closedCount > 0, onRecentlyClosed)),
    listOf(
      bulkClose("Close everything below", tabsToTheRight()),
      bulkClose("Close duplicates", duplicateTabs()),
      bulkClose("Close favourited", favouritedTabs { known[it]?.favourited == true }),
      bulkClose("Close all but current", otherTabs()),
    ),
    listOf(QueueMenuEntry("Clear everything…", onClick = onClearEverything)),
  )
}

@Composable
internal fun QueueMenuButton(groups: () -> List<List<QueueMenuEntry>>) {
  var isOpen by remember { mutableStateOf(false) }
  Box {
    IconButton(onClick = { isOpen = true }) { Icon(more_vert, contentDescription = "More") }
    GroupedMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
      val shown = groups()
      shown.forEachIndexed { index, entries ->
        MenuGroup(index, shown.size) {
          for (entry in entries) {
            MenuAction(
              text = { Text(entry.label) },
              enabled = entry.enabled,
              onClick = {
                isOpen = false
                entry.onClick()
              },
            )
          }
        }
      }
    }
  }
}
