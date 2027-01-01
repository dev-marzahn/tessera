package dev.marzahn.sankaku.tabs

import kotlinx.serialization.Serializable

private const val SAVED_NEIGHBOURS = 50

@Serializable
internal data class SavedPath(val path: QueuePath, val nearby: List<BaseStretch>) {
  fun restored(queue: PathQueue): QueuePath {
    val held = path.heldInBase()
    var start = queue.size
    val gone = nearby.asReversed().map { stretch ->
      start = stretch.startIn(queue, atMost = start)
      goneFrom(stretch.items.asSequence(), held, itemBefore = queue.getOrNull(start - 1)?.id, queue)
    }
    return path.copy(gone = gone.asReversed().flatten())
  }
}

internal fun QueuePath.saved(queue: PathQueue): SavedPath =
  SavedPath(this, QueueOrder(queue, gone).stretchesAround(heldInBase(), SAVED_NEIGHBOURS))
