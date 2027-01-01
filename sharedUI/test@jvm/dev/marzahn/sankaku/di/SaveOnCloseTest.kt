package dev.marzahn.sankaku.di

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.SEEN_FILE
import dev.marzahn.sankaku.api.Feed
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.auth.AuthSession
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PostsRepository
import dev.marzahn.sankaku.data.SaveOnClose
import dev.marzahn.sankaku.data.TextFile
import dev.marzahn.sankaku.data.TextFiles
import dev.marzahn.sankaku.features.settings.ClearEverything
import dev.marzahn.sankaku.queue.FeedMark
import dev.marzahn.sankaku.queue.FeedMarks
import dev.marzahn.sankaku.queue.FeedMarksStore
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.queue.TodayStore
import dev.marzahn.sankaku.tabs.RecordingTabStateStore
import dev.marzahn.sankaku.tabs.SavedTabs
import dev.marzahn.sankaku.tabs.TabStateStore
import dev.marzahn.sankaku.tabs.TabsBackground
import dev.marzahn.sankaku.tabs.TabsController
import dev.marzahn.sankaku.testing.TestClock
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.testing.testTokens
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class SaveOnCloseTest {
  private class WatchedFile(name: String) : TextFile {
    private val text = InMemoryTextFile(name = name)

    override val name = name

    var writes = 0

    var duringNextWrite: () -> Unit = {}

    override fun read() = text.read()

    override fun write(text: String) {
      writes++
      duringNextWrite.also { duringNextWrite = {} }()
      this.text.write(text)
    }

    override fun delete() = text.delete()
  }

  private val clock = TestClock()

  private val files = mutableMapOf<String, WatchedFile>()

  private val app = TestKoin()

  private val queueFile get() = file("tabs.json")
  private val seenFile get() = file("seen.json")
  private val todayFile get() = file("today.json")
  private val marksFile get() = file("feed-marks.json")
  private val keptPostsFile get() = file("kept-posts.json")
  private val savedFiles get() = listOf(queueFile, seenFile, todayFile, marksFile, keptPostsFile)

  private val queue get() = app.get<TabsController>()
  private val seen get() = app.get<SeenStore>()
  private val today get() = app.get<TodayStore>()
  private val marks get() = app.get<FeedMarksStore>()

  @AfterTest
  fun stopTheApp() = app.stop()

  private fun file(name: String) = files.getOrPut(name) { WatchedFile(name) }

  private fun TestScope.launchApp() {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    app.stop()
    app.start(
      tokens = testTokens(),
      dispatcher = dispatcher,
      overrides = {
        single<Clock> { clock }
        single<CoroutineContext>(SNAPSHOT_THREAD) { EmptyCoroutineContext }
        single { TextFiles(::file) }
        single(createdAtStart = true) {
          SeenStore(get(SEEN_FILE), get(), get(), io = dispatcher).also { seen -> seen.clearOnSignOut(get(), get()) }
        }
      },
    )
  }

  private suspend fun closeApp() = app.get<SaveOnClose>().start().join()

  private fun keepPosts(vararg ids: String) {
    queue.open(Route.Grid(listOf("artist_a")), background = false)
    ids.forEach { id -> queue.openInBlock(listOf(Route.Post(id, "md5$id", listOf("artist_a")))) }
  }

  private fun keptPosts() = queue.tabs.value.mapNotNull { (it.top as? Route.Post)?.id }

  private fun marksAt(post: String) = FeedMarks(FeedMark(post, 1), at = clock.now.epochSeconds)

  private suspend fun changeEverything(id: String) {
    queue.open(Route.Grid(listOf(id)), background = true)
    val loaded = PostDto(id, "md5$id", rating = "s", status = "active", tagNames = listOf("tag_$id"))
    app.get<PostsRepository>().hold(loaded)
    queue.openInBlock(listOf(Route.Post(id, "md5$id", listOf("artist_a"))))
    seen.record(id, null)
    today.liked(id, on = true)
    marks.set(Feed.Following, marksAt(id))
  }

  private fun assertEverythingHas(id: String) {
    assertTrue(queue.tabs.value.any { it.top == Route.Grid(listOf(id)) })
    assertTrue(seen.isSeen(id))
    assertTrue(today.isLiked(id))
    assertEquals(id, marks.get(Feed.Following)?.top?.post)
  }

  @Test
  fun closingRightAfterClearViewedKeepsTheClearAndItsWayBack() = runTest {
    launchApp()
    keepPosts("p1", "p2", "p3")
    advanceTimeBy(TabsController.SAVE_DELAY * 2)
    clock.advanceBy(1.seconds)
    seen.record("p1", null)
    seen.record("p2", null)
    queue.clearViewed(seen)

    closeApp()
    launchApp()

    assertEquals(listOf("p3"), keptPosts())
    assertEquals(2, queue.closed.value.single().size)
  }

  @Test
  fun closingRightAfterAChangeKeepsItInEachFile() = runTest {
    launchApp()
    changeEverything("last")

    closeApp()
    launchApp()

    assertEverythingHas("last")
    assertContains(keptPostsFile.read().orEmpty(), "tag_last")
  }

  @Test
  fun closingDuringADelayedWriteLeavesTheNewestStateInEachFile() = runTest {
    launchApp()
    changeEverything("older")
    val closings = mutableListOf<Job>()
    fun closeOnAnotherThread() = thread { closings += app.get<SaveOnClose>().start() }.join()
    queueFile.duringNextWrite = {
      queue.open(Route.Grid(listOf("newest")), background = true)
      closeOnAnotherThread()
    }
    seenFile.duringNextWrite = {
      seen.record("newest", null)
      closeOnAnotherThread()
    }
    todayFile.duringNextWrite = {
      today.liked("newest", on = true)
      closeOnAnotherThread()
    }
    marksFile.duringNextWrite = {
      marks.set(Feed.Following, marksAt("newest"))
      closeOnAnotherThread()
    }

    advanceTimeBy(SeenStore.SAVE_DELAY + 1.milliseconds)
    assertEquals(4, closings.size)
    closings.joinAll()
    launchApp()

    assertEverythingHas("newest")
  }

  @Test
  fun closingWithNothingChangedWritesNothing() = runTest {
    launchApp()
    changeEverything("saved")
    closeApp()
    launchApp()
    savedFiles.forEach { it.writes = 0 }

    closeApp()

    assertEquals(savedFiles.map { 0 }, savedFiles.map { it.writes })
  }

  @Test
  fun aBurstOfChangesWhileOpenIsWrittenOnceAfterTheDelay() = runTest {
    launchApp()
    closeApp()
    savedFiles.forEach { it.writes = 0 }

    repeat(5) {
      changeEverything("burst$it")
      advanceTimeBy(100.milliseconds)
    }
    assertEquals(savedFiles.map { 0 }, savedFiles.map { it.writes })
    advanceTimeBy(SeenStore.SAVE_DELAY)
    assertEquals(savedFiles.map { 1 }, savedFiles.map { it.writes })
  }

  @Test
  fun closingAfterClearEverythingWritesNoneOfItBack() = runTest {
    launchApp()
    changeEverything("cleared")

    app.get<ClearEverything>().run()
    closeApp()

    savedFiles.forEach { assertFalse("cleared" in it.read().orEmpty(), it.name) }
  }

  @Test
  fun closingAfterSignOutWritesBackNoneOfTheAccountsHistory() = runTest {
    launchApp()
    changeEverything("cleared")

    app.get<AuthSession>().signOut()
    closeApp()
    launchApp()

    assertFalse(seen.isSeen("cleared"))
    assertFalse(today.isLiked("cleared"))
    assertNull(marks.get(Feed.Following))
  }

  @Test
  fun theMainThreadIsFreeWhileTheQueueIsWritten() = runBlocking {
    val writing = CountDownLatch(1)
    val mainThreadWasFree = CountDownLatch(1)
    val slowStore = object : TabStateStore by RecordingTabStateStore() {
      override fun save(tabs: SavedTabs) {
        writing.countDown()
        check(mainThreadWasFree.await(5, TimeUnit.SECONDS))
        saved.complete(tabs)
      }

      val saved = CompletableDeferred<SavedTabs>()
    }
    val threads = List(2) { Executors.newSingleThreadExecutor().asCoroutineDispatcher() }
    try {
      val (mainThread, workerThread) = threads
      val worker = CoroutineScope(workerThread)
      val controller = withContext(mainThread) {
        TabsController(slowStore, TabsBackground(worker, mainThread)).also {
          it.open(Route.Grid(listOf("artist_a")), background = true)
        }
      }
      val closing = withContext(mainThread) { SaveOnClose(listOf(checkNotNull(controller.saving)), worker).start() }
      assertTrue(writing.await(5, TimeUnit.SECONDS))
      withContext(mainThread) { mainThreadWasFree.countDown() }

      withTimeout(5.seconds) { closing.join() }
      assertTrue(slowStore.saved.isCompleted)
    } finally {
      threads.forEach { it.close() }
    }
  }
}
