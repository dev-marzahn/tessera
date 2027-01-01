package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.ui.components.PlaceText
import dev.marzahn.sankaku.ui.components.ShortSource

internal class BasePlace(val text: PlaceText, val progress: Float? = null, val short: ShortSource? = null)

internal class PlaceNames(private val tabs: TabsController, private val path: QueuePath) {
  private fun titleOf(id: TabId): String = tabs.queueIndex().tabOf(id)?.title.orEmpty()

  fun inItsBlock(id: TabId): BlockPlace? = tabs.blockPlace(tabs.queueIndex().indexOf(id))

  fun inFind(find: Find, finds: Finds = path.finds): PlaceText =
    placeIn(find, finds)?.text ?: PlaceText(titleOf(find.id))

  fun placeIn(find: Find, finds: Finds = path.finds): BlockPlace? {
    val kept = finds.keptWith(find)
    return when {
      find.kind == FindKind.KeptInSource ->
        (inItsBlock(find.id) as? BlockPlace.Kept)?.copy(position = kept.indexOf(find) + 1, count = kept.size)
      find.isSearch && kept.isNotEmpty() -> BlockPlace.Head(titleOf(find.id), kept.size)
      else -> null
    }
  }

  fun inBase(item: TabId): BasePlace = inRun(item) ?: inQueue(item)

  private fun inRun(item: TabId): BasePlace? {
    val run = path.base as? PathBase.Run
    val tally = tabs.keptTally()
    val at = run?.positionOf(item)
    if (tally == null || at == null) return null
    val progress = RunProgress(at + 1, KeptProgress(tally.goneThrough, run.ids.size))
    return BasePlace(PlaceText(tally.kind.pill, progress.figures), progress.decisions.fraction)
  }

  private fun inQueue(item: TabId): BasePlace {
    val index = tabs.queueIndex()
    val at = index.indexOf(item)
    val place = inItsBlock(item)
    if (place != null) return BasePlace(place.text, (place as? BlockPlace.Kept)?.decisions?.fraction, place.short)
    val feed = index.tabOf(item)?.takeIf { it.kind == QueueKind.Feed }
    return BasePlace(PlaceText(feed?.title ?: "item ${index.countedPosition(at)} of ${index.countedItems}"))
  }
}
