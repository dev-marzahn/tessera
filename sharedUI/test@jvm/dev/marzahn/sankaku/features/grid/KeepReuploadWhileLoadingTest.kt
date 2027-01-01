package dev.marzahn.sankaku.features.grid

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.data.HashedPost
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PreviewHash
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.tabs.TabsController
import dev.marzahn.sankaku.testing.TestClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

@OptIn(ExperimentalCoroutinesApi::class)
class KeepReuploadWhileLoadingTest {
  private val picture = "0123456789abcdef".repeat(4)
  private val otherPicture = "fedcba9876543210".repeat(4)
  private val clock = TestClock()
  private val scope = CoroutineScope(SupervisorJob())
  private val reading = TestCoroutineScheduler()
  private val dispatcher = StandardTestDispatcher(reading)
  private val tabs = TabsController(clock = clock)
  private val navigator = TabsNavigator(tabs)
  private val grid = Route.Grid(listOf("fixture_tag"))
  private val seen = SeenStore(
    InMemoryTextFile("""{"version":1,"posts":[],"pictures":[{"i":"kept","h":"$picture"}]}"""),
    clock,
    scope,
    io = dispatcher,
  )
  private val hashes = PreviewHashes(seen, tabs, scope, dispatcher)

  init {
    navigator.goTo(grid)
    navigator.openInNewTab(Route.Post("kept", "md5-kept", grid.tags))
  }

  @AfterTest
  fun tearDown() = scope.cancel()

  private fun keepWhileLoading(id: String, hash: String) {
    hashes.put(HashedPost(id, PreviewHash.decode(hash)!!, parentId = null, created = null))
    val post = PostDto(id = id, md5 = "md5-$id", rating = "s", status = "active")
    keepPost(post, grid.tags, navigator, tabs, seen) {
      hashes.keptCopyOf(hashes.of(it.id).value!!, hashes.keptHashes(tabs.tabs.value))
    }
    hashes.recordKept(id)
  }

  private fun keptIds() = tabs.tabs.value.mapNotNull { (it.top as? Route.Post)?.id }

  @Test
  fun aReuploadKeptBeforeTheLoadEndsLeavesOnlyTheCopyAlreadyKept() {
    keepWhileLoading("reupload", picture)

    reading.runCurrent()

    assertEquals(listOf("kept"), keptIds())
    assertEquals(emptyList(), tabs.closed.value)
  }

  @Test
  fun aReuploadShownWhenTheLoadEndsGivesWayToTheCopyAlreadyKept() {
    keepWhileLoading("reupload", picture)
    tabs.activate(tabs.tabs.value.last().id)

    reading.runCurrent()

    assertEquals(listOf("kept"), keptIds())
    assertEquals("kept", (tabs.activeTab.top as Route.Post).id)
  }

  @Test
  fun aGridShowingTheReuploadWhenTheLoadEndsStays() {
    val gridTab = tabs.tabs.value.first()
    keepWhileLoading("reupload", picture)
    gridTab.push(Route.Post("reupload", "md5-reupload", grid.tags))

    reading.runCurrent()

    assertSame(gridTab, tabs.tabs.value.first())
    assertEquals(listOf("reupload", "kept"), keptIds())
  }

  @Test
  fun aReuploadBrowsedOnFromBeforeTheLoadEndsStays() {
    keepWhileLoading("reupload", picture)
    val added = tabs.tabs.value.last()
    added.push(grid)
    added.push(Route.Post("reupload", "md5-reupload", grid.tags))

    reading.runCurrent()

    assertEquals(listOf("kept", "reupload"), keptIds())
  }

  @Test
  fun anotherPictureKeptBeforeTheLoadEndsStays() {
    keepWhileLoading("other", otherPicture)

    reading.runCurrent()

    assertEquals(listOf("kept", "other"), keptIds())
  }
}
