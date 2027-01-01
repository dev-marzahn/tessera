package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.fonts.icons.close
import com.google.fonts.icons.visibility
import dev.marzahn.sankaku.ui.components.CLOSE_LABEL
import dev.marzahn.sankaku.ui.theme.color

@Stable
internal class WallActions(
  private val controller: TabsController,
  private val undo: ClosedTabUndo,
  private val closing: WallClosing,
  private val wall: () -> Wall,
  private val announce: (String) -> Unit,
  private val onLeave: () -> Unit,
) {
  var held: WallHold? by mutableStateOf(null)

  private fun show(tab: TabState) {
    controller.endKeptRun()
    controller.showAtStart(tab.id)
    onLeave()
  }

  fun showFind(find: WallFind) {
    val shown = wall()
    controller.showFind(find, shown.blocks, shown.posts.run)
    onLeave()
  }

  fun tap(tab: TabState) {
    val shown = wall()
    val inTheRun = shown.posts.inTheRun
    when {
      inTheRun == null -> show(tab)
      tab.id in inTheRun -> goThrough(tab)
      tab.id !in shown.staysListed -> show(tab)
      else -> {
        if (tab !== controller.activeTab) controller.jumpTo(tab.id)
        onLeave()
      }
    }
  }

  fun goThrough(at: TabState) {
    controller.goThrough(wall().posts, at)
    onLeave()
  }

  fun reopen(closed: ClosedTab) {
    undo.reopen(closed)
    onLeave()
  }

  fun canClose(source: WallSource): Boolean = controller.canClose(source.tab)

  fun close(tab: TabState) = closing.close(tab)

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
    WallEntry(CLOSE_LABEL, close, spoken = closeLabel(tab, controller.keptPostsOf(tab))) { close(tab) }

  fun menu(
    onSort: () -> Unit,
    clearViewed: ClearViewed,
    onRecentlyClosed: () -> Unit,
    onClearEverything: () -> Unit,
  ): List<List<QueueMenuEntry>> {
    val shown = wall()
    val counts = shown.counts
    val ofTheWall = listOf(
      QueueMenuEntry("Sort ${grouped(counts.newSources)} new", counts.newSources > 0, onSort),
      QueueMenuEntry("Clear viewed · ${grouped(counts.viewed)}", counts.viewed > 0) { closing.clear(clearViewed) },
    )
    return listOf(ofTheWall) +
      controller.queueMenu(shown.known, counts.closed, onRecentlyClosed, closing::closeAll, onClearEverything)
  }
}
