package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.TextFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class EarlyTabStateStoreTest {
  private val workerThread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

  private val worker = CoroutineScope(workerThread)

  private val v1 = """{"activeIndex":1,"tabs":[${savedGrid("first")},${savedGrid("second")}]}"""

  private val changed = SavedTabs(0, listOf(SavedTab("new", listOf(Route.Grid(listOf("new"))))))

  private fun savedGrid(tag: String) =
    """{"id":"$tag","routes":[{"type":"dev.marzahn.sankaku.Route.Grid","tags":["$tag"]}]}"""

  private class ObservedFile(private val file: TextFile) : TextFile by file {
    val readers = CopyOnWriteArrayList<Thread>()
    private val readStarted = CountDownLatch(1)

    override fun read(): String? {
      readers += Thread.currentThread()
      readStarted.countDown()
      return file.read()
    }

    fun assertReadStarts() = assertTrue(readStarted.await(5, TimeUnit.SECONDS), "nothing read the file early")
  }

  @AfterTest
  fun stopTheWorker() = workerThread.close()

  @Test
  fun theFileIsReadOnceOnAWorkerBeforeTheQueueAsksAndTheQueueOpensAtItsPlace() {
    val file = ObservedFile(InMemoryTextFile(v1))
    val store = EarlyTabStateStore(FileTabStateStore(file), worker)

    file.assertReadStarts()
    val controller = TabsController(store)

    assertEquals(listOf("first", "second"), controller.tabs.value.map { it.id.value })
    assertEquals("second", controller.active.value.value)
    assertNotEquals(Thread.currentThread(), file.readers.single())
  }

  @Test
  fun aSaveAfterTheEarlyLoadBacksUpTheOldVersionAndIsWhatTheNextLoadReturns() {
    val backup = InMemoryTextFile()
    val store = EarlyTabStateStore(FileTabStateStore(InMemoryTextFile(v1), backup), worker)

    TabsController(store)
    store.save(changed)

    assertEquals(v1, backup.read())
    assertEquals(changed.tabs, store.load()?.tabs)
  }
}
