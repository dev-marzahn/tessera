package dev.marzahn.sankaku.queue

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.marzahn.sankaku.data.DiskTextFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

@RunWith(AndroidJUnit4::class)
class SeenStoreMainThreadPerfTest {
  private val instrumentation = InstrumentationRegistry.getInstrumentation()
  private val file = File(instrumentation.targetContext.cacheDir, "seen-perf.json")

  @After
  fun cleanUp() {
    file.delete()
  }

  @Test
  fun measureRecordAndLastSeenAt50000EntriesOnMainThread() {
    val nowEpoch = Clock.System.now().epochSeconds
    val base = nowEpoch - SeenStore.LIMIT
    val payload = buildString(4_000_000) {
      append("""{"version":1,"pruned":$nowEpoch,"posts":[""")
      for (i in 0 until SeenStore.LIMIT) {
        if (i > 0) append(',')
        append("""{"i":"${10_000_000 + i}","m":"${i.toString().padStart(32, '0')}","t":${base + i}}""")
      }
      append("]}")
    }
    file.writeText(payload)

    val scope = CoroutineScope(SupervisorJob())
    try {
      val loadStart = System.nanoTime()
      val store = SeenStore(DiskTextFile(file), scope = scope)
      runBlocking { store.known.first { it } }
      val loadMs = (System.nanoTime() - loadStart) / 1_000_000.0
      assertEquals(SeenStore.LIMIT, store.size)

      val samples = 100
      val recordNs = LongArray(samples)
      val lastSeenNs = LongArray(samples)
      val combinedNs = LongArray(samples)
      val lookupResults = arrayOfNulls<Instant>(samples)

      instrumentation.runOnMainSync {
        for (i in 0 until samples) {
          val postId = "perf-$i"
          val md5 = "a${i.toString().padStart(31, '0')}"
          val t0 = System.nanoTime()
          store.record(postId, md5)
          val t1 = System.nanoTime()
          lookupResults[i] = store.lastSeen("other-$i", md5)
          val t2 = System.nanoTime()
          recordNs[i] = t1 - t0
          lastSeenNs[i] = t2 - t1
          combinedNs[i] = t2 - t0
        }
      }

      for (i in 0 until samples) {
        assertNotNull(lookupResults[i])
      }
      assertEquals(SeenStore.LIMIT, store.size)

      Log.i(TAG, "file=${file.length()} bytes, load=%.2f ms, samples=$samples".format(Locale.ROOT, loadMs))
      Log.i(TAG, "record(): ${formatStats(recordNs)}")
      Log.i(TAG, "lastSeen(): ${formatStats(lastSeenNs)}")
      Log.i(TAG, "record()+lastSeen(): ${formatStats(combinedNs)}")

      val combinedP90Ms = percentileMs(combinedNs.sortedArray(), 0.90)
      assertTrue(
        combinedP90Ms < MAX_COMBINED_P90_MS,
        "expected combined p90 < $MAX_COMBINED_P90_MS ms, got %.4f ms".format(Locale.ROOT, combinedP90Ms),
      )
    } finally {
      scope.cancel()
    }
  }

  private fun percentileMs(sorted: LongArray, percentile: Double): Double =
    sorted[((sorted.size - 1) * percentile).toInt()] / 1_000_000.0

  private fun formatStats(values: LongArray): String {
    val sorted = values.sortedArray()
    val p50 = percentileMs(sorted, 0.50)
    val p90 = percentileMs(sorted, 0.90)
    val p99 = percentileMs(sorted, 0.99)
    val max = sorted.last() / 1_000_000.0
    return "p50=%.4f ms, p90=%.4f ms, p99=%.4f ms, max=%.4f ms".format(Locale.ROOT, p50, p90, p99, max)
  }

  private companion object {
    const val TAG = "SeenStorePerf"
    const val MAX_COMBINED_P90_MS = 5.0
  }
}
