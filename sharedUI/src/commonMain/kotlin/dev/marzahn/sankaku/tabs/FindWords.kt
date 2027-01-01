package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.ui.components.CountPillText
import dev.marzahn.sankaku.ui.components.PillFind
import dev.marzahn.sankaku.ui.components.PlaceText
import dev.marzahn.sankaku.ui.components.ShortSource

internal fun TabsController.findWords(upNext: UpNextState, ahead: Ahead = upNext.ahead()): FindWords? =
  moves.pathNow?.let { FindWords(this, it, ahead, upNext.endTitle) }

private class BasePlace(val text: PlaceText, val progress: Float? = null, val short: ShortSource? = null)

internal class FindWords(
  private val tabs: TabsController,
  now: PathNow,
  private val ahead: Ahead,
  private val endTitle: String,
) {
  private val path = now.path
  private val queue = now.queue
  private val here = path.place(queue)
  private val next = if (ahead is Ahead.Next) path.forward(queue)?.let { Step(it, forward = true) } else null
  private val previous by lazy { path.swipeBack(queue)?.let { Step(it, forward = false) } }
  private val wayOut by lazy { path.wayOut(queue) }

  private val waitingItem: TabId? by lazy {
    here.baseItem.takeIf { it in queue || runPlace(it) != null }
      ?: wayOut.base
      ?: path.baseItemBeside(here.baseItem, queue)
  }

  val isOutsideFinds: Boolean get() = here.isOnBase && (next == null || next.landing == Landing.InTheBase)

  val line: PlaceText?
    get() = (if (next != null) next.line else (ahead as? Ahead.Pane)?.let { PlaceText(it.title) })?.after(NEXT)

  val nextSpoken: String
    get() = next?.takeUnless { it.landing == Landing.Back || it.landing == Landing.On }?.line
      ?.let { ", next ${it.spoken}" }.orEmpty()

  val backToPrevious: PlaceText? get() = previous?.text?.after(BACK_TO)

  fun edgeTo(tab: TabState, outside: PlaceText?): PlaceText? {
    val step = next?.takeIf { it.id == tab.id } ?: previous?.takeIf { it.id == tab.id }
    return if (step == null || step.landing == Landing.InTheBase) outside else step.edge
  }

  fun pill(tapHint: String): CountPillText? {
    val find = here.find
    val base = waitingItem?.let(::basePlace)
    if (find == null || base == null) return null
    val place = findText(find, path.finds)
    val spoken = listOfNotNull(place.name + find.openedForLater, place.figures).joinToString(", ") + nextSpoken
    return CountPillText(
      source = base.text.name.takeIf { base.text.figures != null },
      figures = base.text.figures ?: base.text.name,
      spoken = "$spoken. ${then().replaceFirstChar(Char::uppercase)}. $tapHint",
      progress = base.progress,
      short = base.short,
      find = PillFind(place.figures, here.depth),
    )
  }

  fun paneTitle(tab: TabState): String? {
    if (isOutsideFinds) return null
    val index = tabs.queueIndex()
    val at = index.indexOf(tab.id)
    val find = here.find
    val place = if (find == null) tabs.blockPlace(at) else findPlace(find, path.finds)
    val item = queueItemDescription(index.countedPosition(at), index.countedItems, tab, source = null, place)
    return item + find?.openedForLater.orEmpty() + nextSpoken + if (find == null) "" else ", ${then()}"
  }

  private fun then(): String {
    val levels = wayOut.levels.map { findText(it, path.finds).name }
    val goesBack = levels.isNotEmpty() || wayOut.base == here.baseItem
    return "then ${if (goesBack) "back to " else ""}${(levels + endOfWayOut()).joinToString(", then ")}"
  }

  private fun endOfWayOut(): String = when (val item = wayOut.base) {
    null -> if (endTitle == SORT) SORT else "the ${endTitle.replaceFirstChar(Char::lowercase)}"
    here.baseItem -> basePlace(item).text.spoken
    waitingItem -> "on with ${basePlace(item).text.spoken}"
    else -> with(basePlace(here.baseItem).text) {
      "on with ${listOfNotNull(name, figures?.let { "after $it" }).joinToString(", ")}"
    }
  }

  private inner class Step(path: QueuePath, forward: Boolean) {
    private val place = path.place(queue)
    private val isToCome = this@FindWords.path.finds[path.here.spot]?.isToCome == true

    val id = place.id
    val landing = here.landingOn(place, forward)
    val text = place.find?.let { findText(it, path.finds) } ?: basePlace(id).text

    private val isCounted = place.find?.kind == FindKind.KeptInSource
    private val named = if (isCounted) text else PlaceText(text.name)

    val line: PlaceText?
      get() = when (landing) {
        Landing.InTheBase, Landing.InTheSearch -> null
        Landing.Back -> text.takeUnless { here.find?.isSearch == true }
        Landing.On -> text
        Landing.FoundHere -> if (isToCome) counted("found here", landing) else named
        Landing.OpenedForLater, Landing.FoundEarlier, Landing.NextFind ->
          if (isToCome && here.isOnBase && place.isLeftBehind) counted("found earlier", Landing.FoundEarlier) else named
      }

    val edge: PlaceText?
      get() = when (landing) {
        Landing.FoundHere -> PlaceText(FOUND_HERE, named.figures)
        Landing.FoundEarlier -> PlaceText("Found earlier", named.figures)
        Landing.NextFind -> PlaceText("Next find", named.figures)
        Landing.OpenedForLater -> PlaceText("Opened for later")
        Landing.On -> text.after("On to ")
        Landing.Back -> text.after(BACK_TO)
        Landing.InTheBase, Landing.InTheSearch -> null
      }

    private fun counted(words: String, found: Landing) =
      PlaceText("${this@FindWords.path.countToCome(found, queue)} $words")
  }

  private fun findText(find: Find, finds: Finds): PlaceText =
    findPlace(find, finds)?.text ?: PlaceText(titleOf(find.id))

  private fun findPlace(find: Find, finds: Finds): BlockPlace? {
    val kept = finds.keptWith(find)
    return when {
      find.kind == FindKind.KeptInSource ->
        (tabs.blockPlace(tabs.queueIndex().indexOf(find.id)) as? BlockPlace.Kept)
          ?.copy(position = kept.indexOf(find) + 1, count = kept.size)
      find.isSearch && kept.isNotEmpty() -> BlockPlace.Head(titleOf(find.id), kept.size)
      else -> null
    }
  }

  private fun titleOf(id: TabId): String = tabs.queueIndex().tabOf(id)?.title.orEmpty()

  private fun basePlace(item: TabId): BasePlace = runPlace(item) ?: queuePlace(item)

  private fun runPlace(item: TabId): BasePlace? {
    val run = path.base as? PathBase.Run
    val tally = tabs.keptTally()
    val at = run?.positionOf(item)
    if (tally == null || at == null) return null
    val progress = RunProgress(at + 1, KeptProgress(tally.goneThrough, run.ids.size))
    return BasePlace(PlaceText(tally.kind.pill, progress.figures), progress.decisions.fraction)
  }

  private fun queuePlace(item: TabId): BasePlace {
    val index = tabs.queueIndex()
    val at = index.indexOf(item)
    val place = tabs.blockPlace(at)
    if (place != null) return BasePlace(place.text, (place as? BlockPlace.Kept)?.decisions?.fraction, place.short)
    val feed = index.tabOf(item)?.takeIf { it.kind == QueueKind.Feed }
    return BasePlace(PlaceText(feed?.title ?: "item ${index.countedPosition(at)} of ${index.countedItems}"))
  }
}

private val Find.openedForLater get() = if (kind == FindKind.ForLater) ", opened for later" else ""

private const val NEXT = "Next: "
private const val BACK_TO = "Back to "
