package dev.marzahn.sankaku.features.books

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import dev.marzahn.sankaku.tabs.LocalQueueSwipe
import dev.marzahn.sankaku.tabs.QueueExit
import dev.marzahn.sankaku.tabs.QueueSwipeState
import dev.marzahn.sankaku.tabs.SwipeWays
import dev.marzahn.sankaku.tabs.TabId
import dev.marzahn.sankaku.tabs.goesThroughFinds
import dev.marzahn.sankaku.ui.components.spatialSpec

@Stable
internal class SwipeOff(val state: QueueSwipeState, private val item: TabId) {
  val moving: Boolean get() = translation != 0f

  val translation: Float get() = state.offsetFor(item) * state.direction

  val keepsThePill: Boolean get() = state.goesThroughFinds(item)

  fun exit(waysPastTheBook: SwipeWays) = QueueExit(item, waysPastTheBook and state.ways)
}

@Composable
internal fun rememberSwipeOff(session: ReaderSession, reader: BookReader, over: TabId?): SwipeOff? {
  val queue = LocalQueueSwipe.current
  if (queue == null || over == null) return null
  val state = if (session.results == null) rememberSwipeBackToThePost(queue, reader) else queue
  val swipeOff = remember(state, over) { SwipeOff(state, over) }
  DisposableEffect(swipeOff, queue) {
    queue.isUnderAPillThatStays = { swipeOff.keepsThePill }
    onDispose { queue.isUnderAPillThatStays = { false } }
  }
  return swipeOff
}

@Composable
private fun rememberSwipeBackToThePost(queue: QueueSwipeState, reader: BookReader): QueueSwipeState {
  val scope = rememberCoroutineScope()
  val spec = spatialSpec<Float>()
  val width = queue.width
  val waysThroughFinds = waysThroughFindsBackToThePost(queue)
  val swipe = remember(reader) {
    QueueSwipeState(scope, spec) {
      reader.close()
      true
    }.apply { ways = SwipeWays.Both }
  }
  SideEffect {
    swipe.width = width
    swipe.direction = queue.direction
    swipe.waysThroughFinds = waysThroughFinds
  }
  return swipe
}

internal fun waysThroughFindsBackToThePost(queue: QueueSwipeState): SwipeWays =
  if (queue.waysThroughFinds.forward) SwipeWays.Both else SwipeWays.None
