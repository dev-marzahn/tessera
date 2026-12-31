package dev.marzahn.sankaku.tabs

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PostType
import dev.marzahn.sankaku.data.PostsRepository
import dev.marzahn.sankaku.data.SaveOnClose
import dev.marzahn.sankaku.data.TextFile
import dev.marzahn.sankaku.data.TextFiles
import dev.marzahn.sankaku.data.WaitingSave
import dev.marzahn.sankaku.di.SNAPSHOT_THREAD
import dev.marzahn.sankaku.features.settings.ClearEverything
import dev.marzahn.sankaku.features.settings.ClearSavedTabs
import dev.marzahn.sankaku.queue.KeptPostStore
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.testing.mockEngine
import dev.marzahn.sankaku.testing.respondJson
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Tag
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTestApi::class)
@Tag("queue")
class KeptPostsAfterRelaunchTest {
  private val files = mutableMapOf<String, TextFile>()

  private val requests = mutableListOf<String>()

  private val app = TestKoin()

  private val queue get() = app.get<TabsController>()
  private val posts get() = app.get<PostsRepository>()
  private val savedKeptPosts get() = file("kept-posts.json").read()

  @AfterTest
  fun stopTheApp() = app.stop()

  private fun file(name: String) = files.getOrPut(name) { InMemoryTextFile(name = name) }

  private fun post(id: String, type: String, tag: String) =
    """{ "id": "$id", "md5": "md5$id", "rating": "s", "status": "active", "file_type": "$type",
         "preview_url": "https://example.org/$id.jpg", "tag_names": ["artist_a", "$tag"] }"""

  private fun TestScope.launchApp(snapshotThread: CoroutineContext = EmptyCoroutineContext) =
    launchApp(UnconfinedTestDispatcher(testScheduler), snapshotThread)

  private fun launchApp(dispatcher: TestDispatcher, snapshotThread: CoroutineContext = EmptyCoroutineContext) {
    app.stop()
    requests.clear()
    app.start(
      dispatcher = dispatcher,
      overrides = {
        single<CoroutineContext>(SNAPSHOT_THREAD) { snapshotThread }
        single { TextFiles(::file) }
      },
      engine = {
        mockEngine(dispatcher) { request ->
          requests += request.url.encodedPath
          when {
            request.url.encodedPath.endsWith("/posts/video") -> respondJson(post("video", "video/mp4", "blue_hair"))
            "recommended_for_post" in request.url.toString() ->
              respondJson("[${post("gif", "image/gif", "Red_Scarf")}]")
            else -> respondJson("""{ "meta": {}, "data": [${post("video", "video/mp4", "blue_hair")}] }""")
          }
        }
      },
    )
  }

  private suspend fun closeApp() = app.get<SaveOnClose>().start().join()

  private fun TestScope.waitForTheSave() = advanceTimeBy(KeptPostStore.SAVE_DELAY + 1.milliseconds)

  private fun keep(id: String) = queue.openInBlock(listOf(Route.Post(id, "md5$id", listOf("artist_a"), "Post $id")))

  private suspend fun keepTheVideo() {
    queue.open(Route.Grid(listOf("artist_a")), background = false)
    posts.gridStart(listOf("artist_a"))
    keep("video")
  }

  private fun keptPost(id: String) = queue.tabs.value.single { (it.top as? Route.Post)?.id == id }

  private suspend fun known() = app.get<TabPosts>().of(queue.openPosts(queue.tabs.value)).first()

  private suspend fun find(query: String): List<String> {
    val page = queueListing(queue.tabs.value, queue.closed.value, inline = null, query, gOnly = false, known = known())
    return page.rows.filterIsInstance<QueueRow.Item>().mapNotNull { (it.tab.top as? Route.Post)?.id }
  }

  @Test
  fun aKeptPostIsFoundByItsTagsAndHasItsTypeWithoutARequest() = runTest {
    launchApp()
    keepTheVideo()
    posts.recommended("video")
    keep("gif")
    closeApp()
    launchApp()

    assertEquals(listOf("video"), find("blue hair"))
    assertEquals(listOf("gif"), find("red_scarf"))
    assertEquals(mapOf("video" to PostType.Video, "gif" to PostType.Gif), known().mapValues { it.value.type })
    assertEquals(emptyList(), requests)
  }

  @Test
  fun aPostKeptByAnOlderVersionGetsItsTagsOnceItIsLoaded() = runTest {
    launchApp()
    keepTheVideo()
    closeApp()
    files.remove("kept-posts.json")
    launchApp()
    waitForTheSave()

    assertEquals(emptyList(), find("blue_hair"))
    assertNull(known()["video"]?.type)
    assertEquals(listOf("video"), find("artist_a"))
    assertEquals(emptyList(), requests)

    posts.fullPost("video")
    waitForTheSave()
    assertEquals(listOf("video"), find("blue_hair"))
    assertEquals(PostType.Video, known()["video"]?.type)
    assertContains(assertNotNull(savedKeptPosts), "blue_hair")
    launchApp()

    assertEquals(listOf("video"), find("blue_hair"))
  }

  @Test
  fun aFailedSnapshotReadIsTriedAgainAtTheNextChange() = runTest {
    val snapshotThread = FlakySnapshotThread(StandardTestDispatcher(testScheduler))
    launchApp(snapshotThread)
    snapshotThread.failing = true
    keepTheVideo()
    waitForTheSave()
    assertNull(savedKeptPosts)

    snapshotThread.failing = false
    keep("gif")
    waitForTheSave()

    assertContains(assertNotNull(savedKeptPosts), "blue_hair")
  }

  @Test
  fun aFailedSnapshotReadOnClosingLeavesTheOtherSavesRunning() = runTest {
    val snapshotThread = FlakySnapshotThread(StandardTestDispatcher(testScheduler))
    launchApp(snapshotThread)
    keepTheVideo()
    snapshotThread.failing = true
    var otherFileSaved = false
    val slowSave = object : WaitingSave {
      override suspend fun saveNow() {
        delay(1.seconds)
        otherFileSaved = true
      }
    }

    SaveOnClose(listOf(slowSave, app.get<KeptPostTracker>()), app.get()).start().join()

    assertTrue(otherFileSaved)
    snapshotThread.failing = false
    closeApp()
    assertContains(assertNotNull(savedKeptPosts), "blue_hair")
  }

  @Test
  @Tag("heavy")
  fun openingTheQueuePageAndUsingFindSendsNoRequest() {
    runTest {
      launchApp()
      keepTheVideo()
      keep("gif")
      closeApp()
    }
    runComposeUiTest {
      launchApp(UnconfinedTestDispatcher())
      setContent {
        SankakuTheme { PhoneQueuePage(controller = queue, posts = app.get(), seen = app.get(), folding = false) }
      }
      onNodeWithContentDescription("Find in queue").performClick()
      onNodeWithText("Find by title or tag").performTextInput("blue hair")
      waitForIdle()

      onNodeWithText("Post video").assertExists()
      onNodeWithText("Post gif").assertDoesNotExist()
      assertEquals(emptyList(), requests)
    }
  }

  @Test
  fun droppingAPostRemovesItsTagsAndUndoBringsThemBack() = runTest {
    launchApp()
    keepTheVideo()
    closeApp()
    launchApp()

    val dropped = assertNotNull(queue.close(keptPost("video").id))
    closeApp()
    assertNull(savedKeptPosts)

    queue.reopen(dropped)
    closeApp()
    assertContains(assertNotNull(savedKeptPosts), "blue_hair")
    launchApp()
    assertEquals(listOf("video"), find("blue_hair"))
  }

  @Test
  fun clearingTheQueueRemovesTheTagsAtOnce() = runTest {
    val clears = listOf<suspend () -> Unit>(
      { app.get<ClearSavedTabs>().run() },
      { app.get<ClearEverything>().run() },
    )
    for (clear in clears) {
      launchApp()
      keepTheVideo()
      closeApp()
      assertContains(assertNotNull(savedKeptPosts), "blue_hair")

      clear()

      assertNull(savedKeptPosts)
    }
  }

  @Test
  fun aDamagedFileIsGoneOnceTheQueueIsCleared() = runTest {
    file("kept-posts.json").write("""{"tags":["blue_hair"],"posts":[{"id":"video","rating":"s","tags":[7]}]}""")
    launchApp()

    app.get<ClearSavedTabs>().run()

    assertNull(savedKeptPosts)
  }
}
