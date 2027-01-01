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
  upNext: UpNextState = koinInject(),
  blockOffer: BlockOffer? = blockOfferOrNull(),
  swipe: BarSwipe = BarSwipe.MovesQueue,
  backdrop: BarBackdrop = BarBackdrop.Page,
  besidePill: Modifier = Modifier,
) {
  val openOnly = backdrop == BarBackdrop.ListedBook
  val tips = upNext.tips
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
  val overPill = upNext.overPill(blockOffer, backdrop)
  val doneWith = (overPill as? OverPill.DoneWith)?.source
  fun takeDoneWith() = blockOffer?.take(undo) == true
  val actions = if (openOnly) emptyList() else listOfNotNull(
    doneWith?.let { CustomAccessibilityAction(controller.closeLabelOf(it)) { takeDoneWith() } },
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
    blockOffer?.waitUnder(card, isFindLineDue, shownBlock = queueIndex.contiguousBlockOf(active)?.head)
  }
  val swipesQueue = swipe != BarSwipe.LeftToThePage
  val keptAfter = (place as? BlockPlace.Head)?.source?.takeIf { fullPill && swipesQueue }
  val tipsDue = PillTipsDue(
    openedInFront = current?.takeIf { fullPill && it.top?.isLone != true && controller.openerOf(it) != null }?.title,
    keptAfter = keptAfter,
    keptBooks = keptAfter != null && current != null &&
      queueIndex.firstKeptInBlock(current.id)?.kind == QueueKind.KeptBook,
    swipe = ahead is Ahead.Item && fullPill && swipesQueue,
    twoTabs = tabs.size >= 2,
    reopenable = closed.isNotEmpty() && pending == null && !openOnly,
  )
  if (backdrop == BarBackdrop.Page) OfferPillTips(tips, tipsDue)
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
      LiveAnnouncement(undoWords?.spokenWithUndo.orEmpty())
      LiveAnnouncement(doneWith?.let { "Done with ${it.title}? Close available" }.orEmpty())
    },
    pill = {
      val line: (@Composable () -> Unit)? = when (overPill) {
        is OverPill.OfATip -> null
        is OverPill.DoneWith -> {
          {
            val source = overPill.source
            DoneWithChip(source.title, onClose = { takeDoneWith() }, label = controller.closeLabelOf(source))
          }
        }
        OverPill.Line -> (words.line ?: baseComingNext)?.let { { BlockEndLine(it) } }
      }
      PillWithLine(
        line = line,
        modifier = Modifier.hidesOnScroll(hideOnScroll),
        isLineInThePillWhereItFits = baseComingNext != null && overPill == OverPill.Line,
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
            val tip = (overPill as? OverPill.OfATip)?.tip
            if (tip != null && tipsDue.has(tip)) {
              TipAnchor(
                tip,
                tips,
                visible = rememberIsOut(hideOnScroll),
                modifier = Modifier.matchParentSize(),
                text = tipsDue.textOf(tip),
                action = TipAction(SHOW_QUEUE, onOpenQueue).takeIf { tip == Tip.OpenedInFront },
              )
            }
          },
        )
      }
    },
  )
}

private fun TabsController.closeLabelOf(source: LeavingBlock.Done): String =
  doneWithLabel(source.title) + keptStaySuffix(keptPostsOf(source.head))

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
  val passesFinds = finds?.passesFinds == true
  val line = finds?.line?.takeIf { passesFinds || !openOnly }
  return BarWords(pill, line, isLineForAFind = passesFinds && line != null)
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

private data class PillTipsDue(
  val openedInFront: String?,
  val keptAfter: String?,
  val keptBooks: Boolean,
  val swipe: Boolean,
  val twoTabs: Boolean,
  val reopenable: Boolean,
) {
  fun has(tip: Tip): Boolean = when (tip) {
    Tip.OpenedInFront -> openedInFront != null
    Tip.KeptWaits -> keptAfter != null
    Tip.QueueSwipe -> swipe
    Tip.TabList -> twoTabs
    Tip.ReopenHold -> reopenable
    Tip.GridGestures, Tip.KeepLoop, Tip.LongPressFavourite, Tip.WayBack, Tip.LaterHint -> false
  }

  fun textOf(tip: Tip): String = when {
    tip == Tip.OpenedInFront && openedInFront != null -> openedInFrontText(openedInFront)
    tip == Tip.KeptWaits && keptAfter != null -> keptWaitsText(keptAfter, keptBooks)
    else -> tip.text
  }
}

private val pillTipsInOrder = listOf(Tip.OpenedInFront, Tip.KeptWaits, Tip.QueueSwipe, Tip.TabList, Tip.ReopenHold)

@Composable
private fun OfferPillTips(tips: Tips, due: PillTipsDue) {
  val currentTip = tips.current
  LaunchedEffect(
    due,
    tips.secondTabAppeared,
    currentTip,
    tips.resting,
    tips.visitSpent,
    tips.hasLineOverPill,
  ) {
    if (currentTip?.isOverPill == true && !due.has(currentTip)) tips.dismissed(currentTip)
    if (currentTip != null || tips.resting) return@LaunchedEffect
    val _ = pillTipsInOrder
      .filter { due.has(it) && (it != Tip.TabList || tips.secondTabAppeared) }
      .any(tips::offer)
  }
}

@Composable
private fun rememberIsOut(hideOnScroll: HideOnScroll?): Boolean {
  val isOut by remember(hideOnScroll) { derivedStateOf { (hideOnScroll?.hiddenBy ?: 0f) == 0f } }
  return isOut
}

val LocalOpenTabList = staticCompositionLocalOf<() -> Unit> { {} }

internal const val COUNT_PILL = "Count pill"

internal const val SHOW_QUEUE = "Show queue"

internal val BACK_TO_SORT = backToLabel(SORT)
