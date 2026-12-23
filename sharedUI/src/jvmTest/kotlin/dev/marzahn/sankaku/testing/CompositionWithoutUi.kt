package dev.marzahn.sankaku.testing

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

private const val FRAME_NANOS = 16_000_000L
private const val MAX_FRAMES = 100

internal fun runCompositionWithoutUi(test: CompositionWithoutUi.() -> Unit) = runTest {
  val composition = CompositionWithoutUi(this)
  try {
    composition.test()
  } finally {
    composition.dispose()
  }
}

internal fun TestScope.composeWithoutUi(content: @Composable () -> Unit): CompositionWithoutUi =
  CompositionWithoutUi(this).apply { setContent(content) }

@OptIn(ExperimentalCoroutinesApi::class)
internal class CompositionWithoutUi(private val scope: TestScope) {
  private val frames = BroadcastFrameClock()
  private val recomposer = Recomposer(scope.backgroundScope.coroutineContext + frames)
  private val composition = Composition(NoNodes, recomposer)
  private var frameTime = 0L

  init {
    scope.backgroundScope.launch(frames) { recomposer.runRecomposeAndApplyChanges() }
  }

  fun setContent(content: @Composable () -> Unit) {
    composition.setContent(content)
    settle()
  }

  fun change(change: () -> Unit) {
    change.invoke()
    settle()
  }

  fun dispose() {
    composition.dispose()
    recomposer.cancel()
  }

  private fun settle() {
    repeat(MAX_FRAMES) {
      Snapshot.sendApplyNotifications()
      scope.runCurrent()
      if (!frames.hasAwaiters && !Snapshot.current.hasPendingChanges()) return
      frameTime += FRAME_NANOS
      frames.sendFrame(frameTime)
      scope.runCurrent()
    }
    error("Still changing after $MAX_FRAMES frames")
  }
}

private object NoNodes : AbstractApplier<Unit>(Unit) {
  override fun insertTopDown(index: Int, instance: Unit) = refuse()
  override fun insertBottomUp(index: Int, instance: Unit) = refuse()
  override fun remove(index: Int, count: Int) = refuse()
  override fun move(from: Int, to: Int, count: Int) = refuse()
  override fun onClear() = Unit

  private fun refuse(): Nothing = error("This composition has no UI to draw to")
}
