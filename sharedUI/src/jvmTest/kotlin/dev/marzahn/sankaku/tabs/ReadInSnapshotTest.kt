package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshots.Snapshot
import java.util.Collections
import java.util.concurrent.Executors
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

@OptIn(DelicateCoroutinesApi::class, ExperimentalCoroutinesApi::class)
class ReadInSnapshotTest {
  @Test
  fun aWriteAnotherThreadHasNotAppliedIsNeverAppliedOnTheReader() = withSnapshotThread { snapshots ->
    val read = mutableIntStateOf(0)
    val derived = derivedStateOf { read.intValue }
    val unrelated = mutableIntStateOf(0)
    val appliedOn = Collections.synchronizedSet(HashSet<Thread>())
    val observer = Snapshot.registerApplyObserver { changed, _ ->
      if (unrelated in changed) appliedOn += Thread.currentThread()
    }
    val reader = ReaderWithAPendingWrite { onAnotherThread { unrelated.intValue++ } }
    try {
      val value = withContext(reader) { readInSnapshot(snapshots, capture = { Unit }, read = { derived.value }) }

      assertEquals(0, value)
      assertFalse(reader.thread in appliedOn, "no apply observer ran on the reader's thread")
    } finally {
      observer.dispose()
      reader.close()
      Snapshot.sendApplyNotifications()
    }
  }

  @Test
  fun captureAndSnapshotSeeTheSameMoment() = withSnapshotThread { snapshots ->
    val state = mutableIntStateOf(7)
    var capturedOn: Thread? = null
    val result = readInSnapshot(
      snapshots,
      capture = {
        capturedOn = Thread.currentThread()
        "tag"
      },
      read = { label -> "$label:${state.intValue}" },
    )

    assertEquals("tag:7", result)
    assertEquals("snapshots", capturedOn?.name?.substringBefore(" "))
  }

  private fun withSnapshotThread(test: suspend CoroutineScope.(snapshots: CoroutineDispatcher) -> Unit) = runBlocking {
    val snapshots = newSingleThreadContext("snapshots")
    try {
      test(snapshots)
    } finally {
      snapshots.close()
    }
  }

  private class ReaderWithAPendingWrite(private val writeElsewhere: () -> Unit) : CoroutineDispatcher(), AutoCloseable {
    private val executor = Executors.newSingleThreadExecutor()

    val thread: Thread = executor.submit<Thread> { Thread.currentThread() }.get()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
      executor.execute {
        writeElsewhere()
        block.run()
      }
    }

    override fun close() = executor.shutdown()
  }

  private fun onAnotherThread(work: () -> Unit) {
    val thread = Thread(work)
    thread.start()
    thread.join()
  }
}
