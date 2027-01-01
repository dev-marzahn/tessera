package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.marzahn.sankaku.data.AccessibilitySettings
import dev.marzahn.sankaku.isLone
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.ui.Tip
import dev.marzahn.sankaku.ui.Tips
import dev.marzahn.sankaku.ui.components.BlockEndLine
import dev.marzahn.sankaku.ui.components.BottomRowLayout
import dev.marzahn.sankaku.ui.components.DoneWithChip
import dev.marzahn.sankaku.ui.components.doneWithLabel
import dev.marzahn.sankaku.ui.components.CLOSE_LABEL
import dev.marzahn.sankaku.ui.components.CloseCorner
import dev.marzahn.sankaku.ui.components.CountPill
import dev.marzahn.sankaku.ui.components.CountPillText
import dev.marzahn.sankaku.ui.components.HideOnScroll
import dev.marzahn.sankaku.ui.components.LiveAnnouncement
import dev.marzahn.sankaku.ui.components.PillAsLaidOut
import dev.marzahn.sankaku.ui.components.PillRow
import dev.marzahn.sankaku.ui.components.PillTap
import dev.marzahn.sankaku.ui.components.PillWithLine
import dev.marzahn.sankaku.ui.components.PlaceText
import dev.marzahn.sankaku.ui.components.TipAnchor
import dev.marzahn.sankaku.ui.TipAction
import dev.marzahn.sankaku.ui.keptWaitsText
import dev.marzahn.sankaku.ui.openedInFrontText
import dev.marzahn.sankaku.ui.components.UndoChip
import dev.marzahn.sankaku.ui.components.hidesOnScroll
import kotlin.math.roundToInt
import org.koin.compose.koinInject

@Composable
fun QueueBar(
  onOpenQueue: () -> Unit,
  modifier: Modifier = Modifier,
  hideOnScroll: HideOnScroll? = null,
  bottom: Dp = 0.dp,
  controller: TabsController = koinInject(),
  undo: ClosedTabUndo = koinInject(),
  settings: AccessibilitySettings = koinInject(),
  tips: Tips = koinInject(),
  upNext: UpNextState = koinInject(),
  blockOffer: BlockOffer? = blockOfferOrNull(),
  openOnly: Boolean = false,
  swipe: BarSwipe = BarSwipe.MovesQueue,
  overPicture: Boolean = false,
  besidePill: Modifier = Modifier,
) {
  val queueIndex = controller.queueIndex()
  val tabs = queueIndex.tabs
  val active by controller.active.collectAsStateWithLifecycle()
  val closed by controller.closed.collectAsStateWithLifecycle()
  val pending by undo.pending.collectAsStateWithLifecycle()
  val undoWords = pending?.let { it.closing.words(it.closed) }
  val wordsLeaving = remember { arrayOfNulls<Closing.Words>(1) }
  val chipWords = undoWords ?: wordsLeaving[0]
  SideEffect { if (undoWords != null) wordsLeaving[0] = undoWords }
  val showButtons by settings.showQueueButtons.collectAsStateWithLifecycle()
  val buttons = showButtons && !openOnly
  val index = queueIndex.indexOf(active).coerceAtLeast(0)
  val card = upNext.card
  val ahead = upNext.ahead()
  val behind = upNext.behind()
  val goNext: () -> Unit = {
    tips.used(Tip.QueueSwipe)
    upNext.forward()
  }
  val close: () -> Unit = { undo.close(active) }
  val current = tabs.getOrNull(index)
  val closable = current == null || controller.canClose(current)
  val closeName = current?.let { queueCloseLabel(it, controller.keptPostsOf(it)) } ?: CLOSE_LABEL
  val doneWith = blockOffer?.title?.takeIf {
    blockOffer.pending != null && !openOnly && card == null && upNext.sortGoneInto == null
  }
  val doneWithName = doneWith?.let { title ->
    val keptStay = blockOffer.pending?.let(controller::keptPostsOf) ?: 0
    "${doneWithLabel(title)}${keptStaySuffix(keptStay)}"
  }
  fun takeDoneWith() = blockOffer?.take(undo) == true
  val actions = if (openOnly) emptyList() else listOfNotNull(
    doneWithName?.let { CustomAccessibilityAction(it) { takeDoneWith() } },
    CustomAccessibilityAction(PREVIOUS_ITEM) { upNext.back(); true }.takeIf { behind != null },
    aheadAction(ahead) { upNext.forward() },
    CustomAccessibilityAction(closeName) { close(); true }.takeIf { closable },
    undoWords?.let { CustomAccessibilityAction(it.undo) { undo.undo(); true } },
  )
  val slide = besidePill.offset { IntOffset(0, hideOnScroll?.hiddenBy?.roundToInt() ?: 0) }
  val place = controller.blockPlace(index)
  val fullPill = card == null && !openOnly
  val tapBacksToSort = upNext.sortGoneInto != null && !openOnly
  val pillTap = remember(tapBacksToSort, upNext, onOpenQueue) {
    if (tapBacksToSort) PillTap(BACK_TO_SORT, BACK_TO_SORT, upNext::backToSort)
    else PillTap(SHOW_QUEUE, OPEN_QUEUE, onOpenQueue)
  }
  val words = controller.barWords(upNext, index, openOnly, pillTap.hint)
  val baseComingNext = words.pill.baseComingNext
  val pillAsLaidOut = remember(baseComingNext != null) { PillAsLaidOut() }
  val isFindLineDue = when {
    words.isLineForAFind -> true
    baseComingNext != null -> pillAsLaidOut.holdsNext?.not()
    else -> false
  }
  SideEffect {
    if (openOnly) return@SideEffect
    tips.lineOverPill(isFindLineDue ?: (tips.current == null))
    blockOffer?.holdBack(
      card is UpNextCard.Found || isFindLineDue ?: (blockOffer.pending == null),
      shownBlock = queueIndex.contiguousBlockOf(active)?.head,
    )
  }
  val swipesQueue = swipe != BarSwipe.LeftToThePage
  val keptAfter = (place as? BlockPlace.Head)?.source?.takeIf { fullPill && swipesQueue }
  val pillTip = if (overPicture) null else rememberPillTip(
    tips,
    swipeDue = ahead is Ahead.Item && fullPill && swipesQueue,
    twoTabs = tabs.size >= 2,
    reopenable = closed.isNotEmpty() && pending == null && !openOnly,
    barOut = { (hideOnScroll?.hiddenBy ?: 0f) == 0f },
    openedInFront = current?.takeIf { fullPill && it.top?.isLone != true && controller.openerOf(it) != null }?.title,
    keptAfter = keptAfter,
    keptBooks = keptAfter != null && current != null &&
      queueIndex.firstKeptInBlock(current.id)?.kind == QueueKind.KeptBook,
    onOpenQueue = onOpenQueue,
  )
  val undoPresses = remember { MutableInteractionSource() }
  PillRow(
    modifier
      .then(if (openOnly) Modifier else Modifier.hiddenUnderAPillThatStays(LocalQueueSwipe.current))
      .fillMaxWidth()
      .height(BottomRowLayout.Height + bottom),
    bottom = bottom,
    start = {
      if (buttons && closable) {
        CloseCorner(
          canReopen = closed.isNotEmpty(),
          onClose = close,
          onReopen = undo::reopenLatest,
          modifier = slide,
          closeLabel = closeName,
        )
      }
    },
    undo = undo@{
      if (openOnly) return@undo
      UndoChip(
        visibleState = rememberUndoShown(pending, undo),
        onUndo = undo::undo,
        label = chipWords?.undo ?: UNDO_CLOSE_LABEL,
        interactionSource = undoPresses,
        modifier = slide.barSwipe(swipe, from = active),
      )
      LiveAnnouncement(undoWords?.let { "${it.spoken}. Undo available" }.orEmpty())
      LiveAnnouncement(doneWith?.let { "Done with $it? Close available" }.orEmpty())
    },
    pill = {
      val line: (@Composable () -> Unit)? = when {
        pillTip != null -> null
        doneWith != null -> {
          { DoneWithChip(doneWith, onClose = { takeDoneWith() }, label = doneWithName ?: doneWithLabel(doneWith)) }
        }
        else -> (words.line ?: baseComingNext)?.let { { BlockEndLine(it) } }
      }
      PillWithLine(
        line = line,
        modifier = Modifier.hidesOnScroll(hideOnScroll),
        isLineInThePillWhereItFits = baseComingNext != null && doneWith == null,
      ) {
        CountPill(
          text = words.pill,
          tap = pillTap,
          canReopen = closed.isNotEmpty() && !openOnly,
          onReopen = undo::reopenLatest,
          actions = actions,
          arrows = buttons,
          onPrevious = { upNext.back() },
          onNext = goNext,
          previousLabel = behind?.label ?: PREVIOUS_ITEM,
          nextLabel = aheadLabel(ahead),
          previousEnabled = behind != null,
          nextEnabled = ahead != Ahead.Nothing,
          modifier = Modifier.testTag(COUNT_PILL).barSwipe(swipe, from = active),
          laidOut = pillAsLaidOut,
          tip = {
            pillTip?.let {
              TipAnchor(it.tip, tips, it.shown, Modifier.matchParentSize(), text = it.text, action = it.action)
            }
          },
        )
      }
    },
  )
}

internal class BarWords(val pill: CountPillText, val line: PlaceText?, val isLineForAFind: Boolean)

internal fun TabsController.barWords(
  upNext: UpNextState,
  index: Int,
  openOnly: Boolean,
  tapHint: String = OPEN_QUEUE,
): BarWords {
  val card = upNext.card
  val place = blockPlace(index)
  val finds = if (card == null) findWords(upNext) else null
  val afterTheBlock = if (card == null && !openOnly) upNext.ahead().title else null
  fun itemText(endCard: UpNextCard.AtEnd?): CountPillText {
    val queueIndex = queueIndex()
    return queueBarPillText(
      controller = this,
      tabs = queueIndex.tabs,
      index = index,
      place = place,
      card = endCard,
      aheadName = afterTheBlock,
      tapHint = tapHint,
      nextFind = finds?.nextSpoken.orEmpty(),
      queueIndex = queueIndex,
    )
  }
  val pill = when (card) {
    is UpNextCard.Found -> upNext.finds.pillText(card.offer)
    is UpNextCard.AtEnd -> itemText(card)
    null -> finds?.pill(tapHint) ?: itemText(endCard = null)
  }
  if (finds?.passesFinds(forward = true) == true) return BarWords(pill, finds.line, isLineForAFind = finds.line != null)
  return BarWords(pill, blockEndLine(place, afterTheBlock)?.let(::PlaceText), isLineForAFind = false)
}

internal fun queueBarPillText(
  controller: TabsController,
  tabs: List<TabState>,
  index: Int,
  queueIndex: QueueIndex,
  place: BlockPlace? = controller.blockPlace(tabs, index),
  card: UpNextCard.AtEnd? = null,
  aheadName: String? = null,
  tapHint: String = OPEN_QUEUE,
  nextFind: String = "",
): CountPillText {
  val runKind = if (card == UpNextCard.KeptEnd) controller.keptTally()?.kind else controller.keptRunKind()
  if (card == null && runKind != null) {
    controller.runProgress()?.let { return runPillText(runKind, it, tapHint, nextFind) }
  }
  val feed = tabs.getOrNull(index)?.takeIf { it.kind == QueueKind.Feed }?.title
  return pillText(
    place,
    queueIndex.countedPosition(index),
    queueIndex.countedItems,
    feed,
    card,
    run = runKind,
    tapHint = tapHint,
    nextSpoken = nextFind.ifEmpty { blockEndSpoken(place, aheadName) },
  )
}

internal fun queueCloseLabel(tab: TabState, keptStay: Int): String = closeLabel(tab, keptStay)

internal fun aheadAction(ahead: Ahead, stepOn: () -> Unit): CustomAccessibilityAction? = when (ahead) {
  is Ahead.Item -> CustomAccessibilityAction(NEXT_ITEM) { stepOn(); true }
  is Ahead.Pane -> CustomAccessibilityAction(ahead.label) { stepOn(); true }
  Ahead.Nothing -> null
}

internal fun aheadLabel(ahead: Ahead): String = when (ahead) {
  is Ahead.Item -> "$NEXT_ITEM: ${ahead.title}"
  is Ahead.Pane -> ahead.label
  Ahead.Nothing -> NEXT_ITEM
}

private class PillTip(val tip: Tip, val shown: Boolean, val text: String = tip.text, val action: TipAction? = null)

@Composable
private fun rememberPillTip(
  tips: Tips,
  swipeDue: Boolean,
  twoTabs: Boolean,
  reopenable: Boolean,
  barOut: () -> Boolean,
  openedInFront: String? = null,
  keptAfter: String? = null,
  keptBooks: Boolean = false,
  onOpenQueue: () -> Unit = {},
): PillTip? {
  val currentTip = tips.current
  val listDue = twoTabs && tips.secondTabAppeared
  val openedDue = openedInFront != null
  val keptDue = keptAfter != null
  LaunchedEffect(
    openedDue,
    keptDue,
    swipeDue,
    listDue,
    twoTabs,
    reopenable,
    currentTip,
    tips.resting,
    tips.visitSpent,
    tips.hasLineOverPill,
  ) {
    if (currentTip == Tip.OpenedInFront && !openedDue) tips.dismissed(Tip.OpenedInFront)
    if (currentTip == Tip.KeptWaits && !keptDue) tips.dismissed(Tip.KeptWaits)
    if (currentTip == Tip.QueueSwipe && !swipeDue) tips.dismissed(Tip.QueueSwipe)
    if (currentTip == Tip.TabList && !twoTabs) tips.dismissed(Tip.TabList)
    if (currentTip == Tip.ReopenHold && !reopenable) tips.dismissed(Tip.ReopenHold)
    if (currentTip != null || tips.resting) return@LaunchedEffect
    if (openedDue && tips.offer(Tip.OpenedInFront)) return@LaunchedEffect
    if (keptDue && tips.offer(Tip.KeptWaits)) return@LaunchedEffect
    if (swipeDue && tips.offer(Tip.QueueSwipe)) return@LaunchedEffect
    if (listDue && tips.offer(Tip.TabList)) return@LaunchedEffect
    if (reopenable) tips.offer(Tip.ReopenHold)
  }
  val currentBarOut by rememberUpdatedState(barOut)
  val out by remember { derivedStateOf { currentBarOut() } }
  return when {
    currentTip == Tip.OpenedInFront && openedInFront != null ->
      PillTip(Tip.OpenedInFront, out, openedInFrontText(openedInFront), TipAction(SHOW_QUEUE, onOpenQueue))
    currentTip == Tip.KeptWaits && keptAfter != null -> PillTip(Tip.KeptWaits, out, keptWaitsText(keptAfter, keptBooks))
    currentTip == Tip.QueueSwipe && swipeDue -> PillTip(Tip.QueueSwipe, out)
    currentTip == Tip.TabList && twoTabs -> PillTip(Tip.TabList, out)
    currentTip == Tip.ReopenHold && reopenable -> PillTip(Tip.ReopenHold, out)
    else -> null
  }
}

val LocalOpenTabList = staticCompositionLocalOf<() -> Unit> { {} }

internal const val COUNT_PILL = "Count pill"

internal const val SHOW_QUEUE = "Show queue"

internal val BACK_TO_SORT = backToLabel(SORT)
