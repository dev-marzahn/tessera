package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.ui.components.CountPillText
import dev.marzahn.sankaku.ui.components.PillFind
import dev.marzahn.sankaku.ui.components.PlaceText

internal fun TabsController.findWords(upNext: UpNextState, ahead: Ahead = upNext.ahead()): FindWords? =
  moves.pathNow?.let { FindWords(this, it, ahead, upNext.endTitle) }

internal class FindWords(
  private val tabs: TabsController,
  now: PathNow,
  private val ahead: Ahead,
  private val endTitle: String,
) {
  private val path = now.path
  private val queue = now.queue
  private val names = PlaceNames(tabs, path)
  private val here = path.place(queue)
  private val next = if (ahead is Ahead.Next) path.forward(queue)?.let(::Step) else null
  private val previous by lazy { path.swipeBack(queue)?.let(::Step) }
  private val backByHistory by lazy { (path.back(queue) as? PathBack.GoesTo)?.let { Step(it.path) } }
  private val wayOut by lazy { path.wayOut(queue) }

  private val base: BasePlace by lazy {
    wayOut.base?.let(names::inBase) ?: BasePlace(endOfBase(), names.inBase(here.baseItem).progress)
  }

  private val isBaseNext: Boolean =
    here.find != null && if (next != null) next.landing == Landing.ToTheBase else ahead is Ahead.Pane

  private val staysInTheBase: Boolean = here.isOnBase && (next == null || next.landing == Landing.InTheBase)

  private val comesNext: PlaceText? by lazy {
    when {
      !passesFinds(forward = true) -> null
      staysInTheBase -> ahead.title?.takeIf { leavesTheBlock() }?.let { PlaceText(it) }
      else -> next?.line
    }
  }

  val line: PlaceText? get() = comesNext?.comingNext()

  val nextSpoken: String
    get() {
      val coming = comesNext?.takeUnless { next?.landing == Landing.BackToAFind } ?: return ""
      val asLastInItsBlock = if (staysInTheBase) blockEndSpoken(names.inItsBlock(here.id), coming.name) else ""
      return asLastInItsBlock.ifEmpty { ", next ${coming.spoken}" }
    }

  fun passesFinds(forward: Boolean): Boolean = here.isFind || (if (forward) next else previous)?.isFind == true

  fun pill(tapHint: String): CountPillText? {
    val find = here.find ?: return null
    val place = names.inFind(find)
    val spoken = listOfNotNull(place.name + find.openedForLater, place.figures).joinToString(", ") + nextSpoken
    return CountPillText(
      source = base.text.name.takeIf { base.text.figures != null },
      figures = base.text.figures ?: base.text.name,
      spoken = "$spoken. ${then().replaceFirstChar(Char::uppercase)}. $tapHint",
      progress = base.progress,
      short = base.short,
      find = PillFind(place.figures, here.depth, isBaseNext),
    )
  }

  fun paneTitle(tab: TabState): String? {
    if (!passesFinds(forward = true)) return null
    val index = tabs.queueIndex()
    val at = index.indexOf(tab.id)
    val find = here.find
    val place = if (find == null) tabs.blockPlace(at) else names.placeIn(find)
    val source = if (find == null) tabs.sourceOf(tab) else null
    val item = queueItemDescription(index.countedPosition(at), index.countedItems, tab, source, place)
    return item + find?.openedForLater.orEmpty() + nextSpoken + if (find == null) "" else ", ${then()}"
  }

  fun peekOn(tab: TabState): PeekWords? = when {
    !passesFinds(forward = true) -> null
    isBaseNext || comesNext != null && next?.isCounted != true -> PeekWords.onlyKind(tab)
    else -> peek(tab)
  }

  fun peekBack(tab: TabState): PeekWords? {
    val landsOnAFind = listOfNotNull(previous, backByHistory).any { it.id == tab.id && it.isFind }
    return if (here.isFind || landsOnAFind) peek(tab) else null
  }

  private fun peek(tab: TabState): PeekWords {
    if (here.find != null && tab.id == wayOut.base) return PeekWords.onlyKind(tab)
    val inThePill = if (here.find == null) names.inBase(here.id) else base
    return PeekWords.of(tab, tabs.sourceOf(tab), said = setOfNotNull(inThePill.text.name, comesNext?.name))
  }

  private fun leavesTheBlock(): Boolean {
    val index = tabs.queueIndex()
    val isLast = (names.inItsBlock(here.id) as? BlockPlace.Kept)?.last == true
    return isLast || next == null || index.tabOf(next.id)?.head != index.tabOf(here.id)?.head
  }

  private fun then(): String {
    val levels = wayOut.levels.map { names.inFind(it).name }
    val goesBack = levels.isNotEmpty() || wayOut.base == here.baseItem
    return "then ${if (goesBack) "back to " else ""}${(levels + baseOnTheWayOut()).joinToString(", then ")}"
  }

  private fun baseOnTheWayOut(): String = when (wayOut.base) {
    null -> if (endTitle == SORT) SORT else "the ${endTitle.replaceFirstChar(Char::lowercase)}"
    here.baseItem -> base.text.spoken
    else -> "on with ${base.text.spoken}"
  }

  private fun endOfBase(): PlaceText {
    val run = tabs.keptTally()?.kind?.takeIf { endTitle != SORT }
    return if (run != null) PlaceText(run.pill, "end") else PlaceText(endTitle)
  }

  private inner class Step(private val stepped: QueuePath) {
    private val place = stepped.place(queue)

    val id = place.id
    val isFind = place.isFind
    val landing = here.landingOn(place)

    val isCounted: Boolean
      get() = path.finds[stepped.here.spot]?.isToCome == true &&
        (landing == Landing.FoundHere || landing == Landing.AnotherFind && here.isOnBase && place.isLeftBehind) &&
        place.isCountedWith(landing)

    val line: PlaceText?
      get() {
        val find = place.find ?: return null
        val text = names.inFind(find, stepped.finds)
        return when {
          landing == Landing.InTheSearch -> null
          isCounted -> PlaceText("${path.countToCome(landing, queue)} ${landing.countedAs}")
          landing == Landing.BackToAFind || find.kind == FindKind.KeptInSource -> text
          else -> PlaceText(text.name)
        }
      }
  }
}

private val Landing.countedAs get() = if (this == Landing.FoundHere) "found here" else "found earlier"

private val Find.openedForLater get() = if (kind == FindKind.ForLater) ", opened for later" else ""
