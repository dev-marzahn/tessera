package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.lazy.grid.LazyGridState

internal fun wallActions(
  tabs: TabsController,
  undo: ClosedTabUndo,
  announce: (String) -> Unit = {},
  wall: () -> Wall = { error("This test shows no wall") },
) = WallActions(tabs, undo, WallClosing(undo, LazyGridState(), onInteract = {}), wall, announce, onLeave = {})
