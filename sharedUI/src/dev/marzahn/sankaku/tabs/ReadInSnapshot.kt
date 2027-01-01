package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.snapshots.Snapshot
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.withContext

internal suspend fun <S, T> readInSnapshot(
  snapshotThread: CoroutineContext,
  capture: () -> S,
  read: (S) -> T,
): T {
  val (captured, base) = withContext(snapshotThread) {
    capture() to Snapshot.global { Snapshot.takeSnapshot() }
  }
  try {
    return base.enter { read(captured) }
  } finally {
    base.dispose()
  }
}
