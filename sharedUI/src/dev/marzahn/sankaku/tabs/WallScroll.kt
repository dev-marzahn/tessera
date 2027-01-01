package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue

@Stable
internal class WallScroll(firstItem: Int, offset: Int = 0) {
  var grid by mutableStateOf(LazyGridState(firstItem, offset))
    private set
  var viewport by mutableIntStateOf(0)

  fun jumpTo(item: Int, offset: Int = 0) {
    if (isMoreThanAScreenAbove(item)) {
      grid = LazyGridState(item, offset)
    } else {
      grid.requestScrollToItem(item, offset)
    }
  }

  private fun isMoreThanAScreenAbove(item: Int): Boolean =
    item + grid.layoutInfo.visibleItemsInfo.size < grid.firstVisibleItemIndex

  companion object {
    val Saver = listSaver<WallScroll, Int>(
      save = { listOf(it.grid.firstVisibleItemIndex, it.grid.firstVisibleItemScrollOffset) },
      restore = { (item, offset) -> WallScroll(item, offset) },
    )
  }
}
