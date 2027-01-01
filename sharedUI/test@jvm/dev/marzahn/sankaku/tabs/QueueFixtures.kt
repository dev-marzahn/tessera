package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.ui.Tips
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.test.TestScope

internal const val UNDO_OUTLIVES_TIMER_MS = 35_000L

internal fun noTips() = Tips(InMemoryTextFile(), touch = false)

internal fun TestScope.inTheBackgroundOnTheTestThread() =
  TabsBackground(backgroundScope, snapshotThread = EmptyCoroutineContext)

internal class FlakySnapshotThread(private val healthy: CoroutineDispatcher) : CoroutineDispatcher() {
  var failing = false

  override fun dispatch(context: CoroutineContext, block: Runnable) {
    check(!failing) { "transient snapshot failure" }
    healthy.dispatch(context, block)
  }
}

internal fun noUpNext(
  tabs: TabsController,
  privacy: PrivacySettings = PrivacySettings(InMemoryTextFile()),
  deck: SortDeck = SortDeck(tabs, ClosedTabUndo(tabs)),
  tips: Tips = noTips(),
  finds: BlockFinds = findsNeverOffered(tabs, deck),
) = UpNextState(tabs, privacy, deck, tips, finds)

private fun findsNeverOffered(tabs: TabsController, deck: SortDeck): BlockFinds {
  val listener = tabs.onBlockLeft
  return BlockFinds(tabs, deck).also { tabs.onBlockLeft = listener }
}

internal fun queueStart(
  tabs: TabsController,
  privacy: PrivacySettings = PrivacySettings(InMemoryTextFile()),
  time: TimeSource.WithComparableMarks = TimeSource.Monotonic,
  deck: SortDeck = SortDeck(tabs, ClosedTabUndo(tabs)),
  upNext: UpNextState = noUpNext(tabs, privacy, deck),
) = QueueStart(tabs, privacy, time, upNext, deck)

internal fun keptPost(id: String, rating: String = "s") =
  Route.Post(id, md5 = "m$id", originTags = emptyList(), label = id, rating = rating)

internal fun TabsController.openSource(tag: String, shown: Boolean = false): TabState {
  val route = Route.Grid(listOf(tag))
  open(route, background = !shown)
  return tabs.value.last { it.top == route }
}

internal fun TabsController.keep(vararg ids: String) = ids.forEach { openInBlock(listOf(keptPost(it))) }

internal fun TabsController.keepInto(into: TabState, id: String, rating: String = "s"): TabState {
  activate(into.id)
  openInBlock(listOf(keptPost(id, rating)))
  return tabs.value.first { (it.top as? Route.Post)?.id == id }
}
