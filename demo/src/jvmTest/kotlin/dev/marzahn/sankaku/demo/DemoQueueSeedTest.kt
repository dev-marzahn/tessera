package dev.marzahn.sankaku.demo

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.PostsApi
import dev.marzahn.sankaku.data.DiskTextFile
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.TextFiles
import dev.marzahn.sankaku.di.TABS_FILE_NAME
import dev.marzahn.sankaku.di.appModules
import dev.marzahn.sankaku.desktopPlatformModule
import dev.marzahn.sankaku.log.CrashReports
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.tabs.FileTabStateStore
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toOkioPath
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DemoQueueSeedTest {
  @AfterTest
  fun tearDown() = stopKoin()

  @Test
  fun generatesFiveThousandDistinctKeptPostsWithEnoughVideos() {
    val saved = DemoQueueSeed.savedTabs(5_000, nowEpochSeconds = 1_700_000_000L)
    val kept = saved.tabs.filter { it.kind == QueueKind.KeptPost }
    val sources = saved.tabs.filter { it.kind == QueueKind.Source }
    assertEquals(5_000, kept.size)
    assertEquals(20, sources.size)
    assertEquals(5_000, kept.map { it.id }.toSet().size)

    val postRoutes = kept.map { it.routes.single() as Route.Post }
    assertEquals(5_000, postRoutes.map { it.id }.toSet().size)
    assertEquals(5_000, postRoutes.map { it.md5 }.toSet().size)

    val first200Videos = postRoutes.take(200).count { route ->
      DemoQueueSeed.resolve(route.id)?.isVideo == true
    }
    assertEquals(50, first200Videos)
  }

  @Test
  fun writeIfMissingSeedsOnceAndLeavesExistingTabsUntouched() {
    val dir = Files.createTempDirectory("tessera-seed-dir-").toFile()
    try {
      assertTrue(DemoQueueSeed.writeIfMissing(dir, keptCount = 12, nowEpochSeconds = 1_700_000_000L))
      val tabsFile = dir.resolve(TABS_FILE_NAME)
      val firstBytes = tabsFile.readText()
      assertTrue(firstBytes.isNotEmpty())

      tabsFile.writeText("""{"sentinel":true}""")
      assertEquals(false, DemoQueueSeed.writeIfMissing(dir, keptCount = 24, nowEpochSeconds = 1_700_000_100L))
      assertEquals("""{"sentinel":true}""", tabsFile.readText())
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test
  fun seededTabsRoundTripAndResolveThroughDemoApi() = runBlocking {
    val scratch = Files.createTempDirectory("tessera-seed-test-").toFile()
    try {
      val filesDir = scratch.resolve("files")
      assertTrue(DemoQueueSeed.writeIfMissing(filesDir, keptCount = 24, nowEpochSeconds = 1_700_000_000L))
      val files = TextFiles { name -> DiskTextFile(File(filesDir, name)) }
      val loaded = FileTabStateStore(files.named(TABS_FILE_NAME)).load()
      assertNotNull(loaded)
      val keptRoutes = loaded.tabs.filter { it.kind == QueueKind.KeptPost }.map { it.routes.single() as Route.Post }
      assertEquals(24, keptRoutes.size)

      val platform = desktopPlatformModule(CrashReports(InMemoryTextFile())) { null }
      val koin = startKoin { modules(appModules(platform, listOf(demoModule(scratch.toOkioPath(), files)))) }.koin
      val api = koin.get<PostsApi>()

      val first = api.byId(keptRoutes[0].id)
      val second = api.full(keptRoutes[1].id)
      val video = api.byId(keptRoutes[3].id)

      assertEquals(keptRoutes[0].id, first.id)
      assertEquals(keptRoutes[1].id, second.id)
      assertNotEquals(first.md5, second.md5)
      assertNotEquals(first.fileUrl, second.fileUrl)
      assertTrue(video.fileType?.startsWith("video/") == true)
      assertTrue(video.sampleUrl?.startsWith("file:") == true)

      val filteredOut = api.keyset(tags = listOf("id:${keptRoutes[0].id}", "nonexistent_tag")).data
      assertEquals(emptyList(), filteredOut)
    } finally {
      scratch.deleteRecursively()
    }
  }
}
