package dev.marzahn.sankaku.tabs

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.marzahn.sankaku.queue.QueueKind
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
  internal var shown: LeavingBlock.Done? by mutableStateOf(null)
    private set

  val pending: TabId? get() = shown?.head

  val title: String? get() = shown?.title

  internal val offered = mutableSetOf<TabId>()

  internal fun show(done: LeavingBlock.Done) {
    offered += done.head
    shown = done
  }

  internal fun end(done: LeavingBlock.Done) {
    if (shown == done) shown = null
  }

  internal fun clear() {
    shown = null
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

  private fun takeHead(): TabId? = pending.also { shown = null }
}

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
  OnLeavingBlock(offer, controller, seen) { said ->
    when (said) {
      LeavingBlock.None -> Unit
      LeavingBlock.QueueDone -> {
        offer.clear()
        val viewed = clearViewed.status().count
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
  OfferLifetime(offer, controller, blockFinds = null)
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
  seen: SeenStore = koinInject(),
  blockFinds: BlockFinds? = blockFindsOrNull(),
) {
  val isQuiet by rememberUpdatedState(quiet)
  OnLeavingBlock(
    offer,
    controller,
    seen,
    judge = { moved -> leftSource(moved.tabs, moved.left, moved.hadKept, moved.now, offer.offered) },
  ) { said ->
    if (said is LeavingBlock.Done && !isQuiet) offer.show(said)
  }
  OfferLifetime(offer, controller, blockFinds)
}

@Composable
private fun OfferLifetime(offer: BlockOffer, controller: TabsController, blockFinds: BlockFinds?) {
  val shown = offer.shown ?: return
  LaunchedEffect(shown) {
    val shownOn = controller.active.value
    if (blockFinds != null) snapshotFlow { blockFinds.offer }.first { it == null }
    merge(flow { delay(OFFER_MILLIS); emit(Unit) }, controller.active.filter { it != shownOn }.map {}).first()
    offer.end(shown)
  }
}

internal fun leftSource(
  tabs: List<TabState>,
  left: TabId?,
  hadKept: Boolean,
  now: TabId,
  offered: Set<TabId>,
): LeavingBlock {
  if (left == null || !hadKept || left in offered || blockHeadOf(tabs, now) == left) return LeavingBlock.None
  val head = tabs.firstOrNull { it.id == left && it.kind == QueueKind.Source } ?: return LeavingBlock.None
  return LeavingBlock.Done(head.id, head.title, seen = 0)
}

private class Moved(
  val tabs: List<TabState>,
  val left: TabId?,
  val hadKept: Boolean,
  val keptBefore: Int,
  val keptNow: Int,
  val now: TabId,
  val seen: (TabState) -> Boolean,
)

@Composable
private fun OnLeavingBlock(
  offer: BlockOffer,
  controller: TabsController,
  seen: SeenStore,
  judge: (Moved) -> LeavingBlock = {
    leavingBlock(it.tabs, it.left, it.hadKept, it.keptBefore, it.keptNow, it.now, offer.offered, it.seen)
  },
  said: (LeavingBlock) -> Unit,
) {
  val last = remember { Shown() }
  val active by controller.active.collectAsStateWithLifecycle()
  val onSaid by rememberUpdatedState(said)
  LaunchedEffect(active) {
    withFrameNanos {}
    val tabs = controller.tabs.value
    val seenNow = { tab: TabState -> !tab.later && tab.seenSinceKept(seen) }
    val keptNow = controller.keptPostsLeftToView(seen)
    val quiet = controller.backClosedTo == active || controller.clearedTo == active
    val result = if (quiet) {
      LeavingBlock.None
    } else {
      judge(Moved(tabs, last.head, last.hadKept, last.keptLeft, keptNow, active, seenNow))
    }
    val head = blockHeadOf(tabs, active)
    val hasKept = blockProgress(tabs, active, seenNow) != null
    last.hadKept = hasKept || (head == last.head && last.hadKept)
    last.head = head
    last.keptLeft = keptNow
    if (head != null && offer.pending == head) offer.clear()
    onSaid(result)
  }
}

internal fun queueDoneText(later: Int) =
  if (later > 0) "Queue done · ${grouped(later)} for later" else "Queue done · nothing kept is left"

private class Shown(var head: TabId? = null, var hadKept: Boolean = false, var keptLeft: Int = 0)

internal const val OFFER_MILLIS = 15_000L
