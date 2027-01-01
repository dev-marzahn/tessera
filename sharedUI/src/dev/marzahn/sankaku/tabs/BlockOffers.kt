package dev.marzahn.sankaku.tabs

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.ui.Message
import dev.marzahn.sankaku.ui.Messages
import dev.marzahn.sankaku.ui.components.AppSnackbarVisuals
import dev.marzahn.sankaku.ui.components.Shortcuts
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import org.koin.compose.koinInject
import org.koin.mp.KoinPlatform

class BlockOffer {
  private var latest: LeavingBlock.Done? by mutableStateOf(null)

  private var isHeldBack by mutableStateOf(false)

  internal val shown: LeavingBlock.Done? get() = latest.takeUnless { isHeldBack }

  internal val shownOrWaiting: TabId? get() = latest?.head

  val pending: TabId? get() = shown?.head

  val title: String? get() = shown?.title

  private val everShown = mutableSetOf<TabId>()

  internal val offered: Set<TabId> get() = everShown

  internal val sourcesLeft = SourcesLeft()

  internal fun show(done: LeavingBlock.Done) {
    latest = done
    noteShown()
  }

  internal fun holdBack(hold: Boolean, shownBlock: TabId?) {
    endOn(shownBlock)
    if (hold == isHeldBack) return
    if (hold) clear()
    isHeldBack = hold
    noteShown()
  }

  private fun noteShown() {
    pending?.let(everShown::add)
  }

  internal fun end(done: LeavingBlock.Done) {
    if (latest == done) clear()
  }

  internal fun endOn(shownBlock: TabId?) {
    if (shownBlock != null && shownOrWaiting == shownBlock) clear()
  }

  internal fun endUnlessOpen(open: List<TabState>) {
    val head = shownOrWaiting ?: return
    if (open.none { it.id == head }) clear()
  }

  internal fun withdrawUnshown() {
    if (isHeldBack) clear()
  }

  internal fun clear() {
    latest = null
  }

  fun take(controller: TabsController, messages: Messages): Boolean {
    val (closed, title) = controller.closeBlock(takeHead() ?: return false) ?: return false
    messages.show(
      Message("Closed “$title” · ${closed.size}", actionLabel = "Undo", short = true) { controller.reopen(closed) },
    )
    return true
  }

  fun take(undo: ClosedTabUndo): Boolean {
    undo.close(takeHead() ?: return false)
    return true
  }

  private fun takeHead(): TabId? = pending.also { clear() }
}

internal fun BlockOffer.waitUnder(card: UpNextCard?, isFindLineDue: Boolean?, shownBlock: TabId?) {
  val givesWay = when (card) {
    is UpNextCard.Found -> true
    is UpNextCard.AtEnd -> null
    null -> isFindLineDue
  }
  holdBack(givesWay ?: (pending == null), shownBlock)
}

internal fun BlockOffer.sourceToOffer(upNext: UpNextState): LeavingBlock.Done? =
  shown?.takeIf { upNext.card == null && upNext.sortGoneInto == null }

@Composable
internal fun blockOfferOrNull(): BlockOffer? = remember { KoinPlatform.getKoinOrNull()?.getOrNull<BlockOffer>() }

@Composable
fun LeavingBlockMessages(
  offer: BlockOffer,
  shownOn: SnackbarHostState,
  afterAction: () -> Unit,
  controller: TabsController = koinInject(),
  seen: SeenStore = koinInject(),
  clearViewed: ClearViewed = koinInject(),
  messages: Messages = koinInject(),
) {
  val history = onceKnown(seen) ?: return
  OnLeavingBlock(offer, controller, history) { said ->
    when (said) {
      LeavingBlock.None -> Unit
      LeavingBlock.QueueDone -> {
        offer.clear()
        val viewed = clearViewed.status()?.count ?: 0
        val text = queueDoneText(controller.keptPostsForLater())
        messages.show(
          if (viewed > 0) {
            Message(text, actionLabel = "Clear viewed · $viewed") { clearViewed() }
          } else {
            Message(text)
          },
        )
      }
      is LeavingBlock.Done -> offer.show(said)
    }
  }
  OfferLifetime(offer, controller)
  val shown = offer.shown ?: return
  LaunchedEffect(shown) {
    if (shownOn.showSnackbar(doneWithVisuals(shown)) == SnackbarResult.ActionPerformed &&
      offer.take(controller, messages)
    ) {
      afterAction()
    }
  }
}

private fun doneWithVisuals(done: LeavingBlock.Done) = AppSnackbarVisuals(
  "Done with ${done.title}?${if (done.seen > 0) " · ${done.seen} seen" else ""}",
  "Close ${Shortcuts.CloseBlock.label}",
  SnackbarDuration.Indefinite,
)

@Composable
fun LeavingBlockOffers(
  offer: BlockOffer,
  quiet: Boolean,
  controller: TabsController = koinInject(),
) {
  val isQuiet by rememberUpdatedState(quiet)
  val active by controller.active.collectAsStateWithLifecycle()
  DisposableEffect(offer, active) {
    offer.withdrawUnshown()
    onDispose {}
  }
  LaunchedEffect(offer, controller, active) {
    withFrameNanos {}
    offer.askAfterMove(controller, isQuiet)
  }
  LaunchedEffect(offer, controller) { controller.tabs.collect(offer::endUnlessOpen) }
  OfferLifetime(offer, controller)
}

@Composable
private fun OfferLifetime(offer: BlockOffer, controller: TabsController) {
  val shown = offer.shown ?: return
  LaunchedEffect(shown) {
    val shownOn = controller.active.value
    merge(flow { delay(OFFER_MILLIS); emit(Unit) }, controller.active.filter { it != shownOn }.map {}).first()
    offer.end(shown)
  }
}

internal fun leavingBlockFor(
  moved: Moved,
  offered: Set<TabId>,
): LeavingBlock = when {
  moved.hadUnviewed && !moved.unviewedNow -> LeavingBlock.QueueDone
  else -> moved.left
    ?.takeIf { moved.hadKept && it != moved.nowHead && it !in offered }
    ?.let { moved.queueIndex.leavingBlockDone(it, moved.seen) }
    ?: LeavingBlock.None
}

internal class Moved(
  val queueIndex: QueueIndex,
  val left: TabId?,
  val hadKept: Boolean,
  val hadUnviewed: Boolean,
  val unviewedNow: Boolean,
  val nowHead: TabId?,
  val seen: (TabState) -> Boolean,
)

@Composable
private fun OnLeavingBlock(
  offer: BlockOffer,
  controller: TabsController,
  seen: SeenStore,
  said: (LeavingBlock) -> Unit,
) {
  val last = remember { Shown() }
  val active by controller.active.collectAsStateWithLifecycle()
  val onSaid by rememberUpdatedState(said)
  LaunchedEffect(active) {
    withFrameNanos {}
    val seenNow = { tab: TabState -> !tab.later && tab.seenSinceKept(seen) }
    val unviewedNow = controller.hasUnviewedKeptPost(seen)
    val queueIndex = controller.queueIndex()
    val contiguous = queueIndex.contiguousBlockOf(active)
    val head = contiguous?.head
    val quiet = controller.backClosedTo == active || controller.clearedTo == active
    val result = if (quiet) {
      LeavingBlock.None
    } else {
      val left = last.block
      val moved = Moved(queueIndex, left.head, left.hadKept, last.hadUnviewed, unviewedNow, head, seenNow)
      leavingBlockFor(moved, offer.offered)
    }
    last.block.moveTo(contiguous)
    last.hadUnviewed = unviewedNow
    offer.endOn(head)
    onSaid(result)
  }
}

internal fun queueDoneText(later: Int) =
  if (later > 0) "Queue done · ${grouped(later)} for later" else "Queue done · nothing kept is left"

private class Shown(val block: BlockShown = BlockShown(), var hadUnviewed: Boolean = false)

internal const val OFFER_MILLIS = 15_000L
