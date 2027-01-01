package dev.marzahn.sankaku.tabs

internal fun wallActions(
  tabs: TabsController,
  undo: ClosedTabUndo,
  announce: (String) -> Unit = {},
  wall: () -> Wall = { error("This test shows no wall") },
) = WallActions(tabs, undo, WallClosing(undo, WallScroll(firstItem = 0), onInteract = {}), wall, announce, onLeave = {})
