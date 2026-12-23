package dev.marzahn.sankaku.demo

import coil3.ImageLoader
import dev.marzahn.conventions.testing.TimeLimit
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.PostsApi
import dev.marzahn.sankaku.data.DiskTextFile
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.TagsRepository
import dev.marzahn.sankaku.data.TextFiles
import dev.marzahn.sankaku.data.Variant
import dev.marzahn.sankaku.di.TABS_FILE_NAME
import dev.marzahn.sankaku.di.appModules
import dev.marzahn.sankaku.desktopPlatformModule
import dev.marzahn.sankaku.images.PostImage
import dev.marzahn.sankaku.log.CrashReports
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.tabs.FileTabStateStore
import dev.marzahn.sankaku.tabs.TabsBackground
import dev.marzahn.sankaku.tabs.TabsController
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toOkioPath
import org.junit.jupiter.api.assertDoesNotThrow
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class DemoQueueSeedTest {
  @AfterTest
  fun tearDown() = stopKoin()

  @Test
  fun generatesFiveThousandDistinctKeptPostsWithEnoughVideos() {
    val saved = DemoQueueSeed.savedTabs(QueueSeed(5_000), nowEpochSeconds = 1_700_000_000L)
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
  fun aSeededDesktopLaunchStartsWithTheKeptPostsAndTheirPictures() = runBlocking {
    val platform = desktopPlatformModule(CrashReports(InMemoryTextFile())) { null }
    val koin = startKoin { modules(appModules(platform, desktopDemoModules(QueueSeed(1_300)))) }.koin

    val tabs = koin.get<TabsController>().tabs.value
    val kept = tabs.filter { it.kind == QueueKind.KeptPost }
    val sources = tabs.filter { it.kind == QueueKind.Source }
    assertEquals(1_300, kept.size)
    assertEquals(kept.map { it.block }.toSet(), sources.map { it.block }.toSet())
    assertEquals(tabs.size, kept.size + sources.size)

    val http = HttpClient(koin.get<HttpClientEngine>())
    val media = koin.get<DemoMedia>()
    val shown = kept.map { it.top as Route.Post }.distinctBy { it.label }
    assertEquals(DemoCatalogue.posts.size, shown.size)
    for (route in shown) {
      val preview = http.get(requireNotNull(koin.get<PostsApi>().byId(route.id).previewUrl)).readRawBytes()
      val bundled = media.find("${requireNotNull(route.label).replace(' ', '-')}-preview.jpg")
      assertContentEquals(requireNotNull(bundled), preview)
    }
  }

  @Test
  fun aSeedQueuePropertyThatIsNoPositiveWholeNumberIsRefusedByName() {
    val property = "sankaku.debug.seedQueue"
    try {
      for (value in listOf("0", "-5", "12.5", "many", "")) {
        System.setProperty(property, value)
        val error = assertFailsWith<IllegalArgumentException>("\"$value\" was accepted") { seedQueueFromProperty() }
        assertTrue(error.message.orEmpty().contains(property))
      }
    } finally {
      System.clearProperty(property)
    }
  }

  @Test
  fun writeIfMissingSeedsOnceAndLeavesExistingTabsUntouched() {
    val dir = Files.createTempDirectory("tessera-seed-dir-").toFile()
    try {
      assertTrue(DemoQueueSeed.writeIfMissing(dir, QueueSeed(12), nowEpochSeconds = 1_700_000_000L))
      val tabsFile = dir.resolve(TABS_FILE_NAME)
      val firstBytes = tabsFile.readText()
      assertTrue(firstBytes.isNotEmpty())

      tabsFile.writeText("""{"sentinel":true}""")
      assertEquals(false, DemoQueueSeed.writeIfMissing(dir, QueueSeed(12), nowEpochSeconds = 1_700_000_100L))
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
      assertTrue(DemoQueueSeed.writeIfMissing(filesDir, QueueSeed(24), nowEpochSeconds = 1_700_000_000L))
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

  @Test
  fun realMediaSeedCoversMp4WebmAndMultiMegapixelImagesFromExternalDir() = runBlocking {
    val scratch = Files.createTempDirectory("tessera-real-seed-test-").toFile()
    try {
      val mediaDir = populateRealMedia(scratch.resolve("real-media"))
      val filesDir = scratch.resolve("files")
      val media = SeedMedia.External(mediaDir)
      assertTrue(
        DemoQueueSeed.writeIfMissing(filesDir, QueueSeed(300, media), nowEpochSeconds = 1_700_000_000L),
      )
      val files = TextFiles { name -> DiskTextFile(File(filesDir, name)) }
      val loaded = FileTabStateStore(files.named(TABS_FILE_NAME)).load()
      assertNotNull(loaded)
      val keptRoutes = loaded.tabs.filter { it.kind == QueueKind.KeptPost }.map { it.routes.single() as Route.Post }
      assertEquals(300, keptRoutes.size)

      val resolved = keptRoutes.map { requireNotNull(DemoQueueSeed.resolve(it.id)) }
      val videos = resolved.filter { it.isVideo }
      assertEquals(75, videos.size)
      assertTrue(videos.any { it.extension == "mp4" && it.width >= 3840 })
      assertTrue(videos.any { it.extension == "mp4" && it.height >= 3840 })
      assertTrue(videos.any { it.extension == "webm" && it.height >= 1920 })
      assertTrue(videos.all { (it.videoSeconds ?: 0.0) in 30.0..120.0 })
      assertTrue(resolved.any { !it.isVideo && it.width * it.height >= 12_000_000 })

      val sampleVideo = videos.first()
      val videoFile = mediaDir.resolve(sampleVideo.fileName).apply { writeBytes(byteArrayOf(1, 2, 3)) }
      val sampleImage = resolved.first { !it.isVideo }
      val imageBytes = byteArrayOf(4, 5, 6)
      mediaDir.resolve(sampleImage.fileName).writeBytes(imageBytes)

      val platform = desktopPlatformModule(CrashReports(InMemoryTextFile())) { null }
      val koin = startKoin {
        modules(appModules(platform, listOf(demoModule(scratch.toOkioPath(), files, media))))
      }.koin
      val api = koin.get<PostsApi>()

      val videoDto = api.byId(sampleVideo.id)
      assertEquals(videoFile.toURI().toString(), videoDto.sampleUrl)
      val imageDto = api.byId(sampleImage.id)
      assertEquals(sampleImage.width, imageDto.fileWidth)
      assertEquals(sampleImage.height, imageDto.fileHeight)
      val fetchedImage = HttpClient(koin.get<HttpClientEngine>()).get(requireNotNull(imageDto.fileUrl)).readRawBytes()
      assertContentEquals(imageBytes, fetchedImage)
    } finally {
      scratch.deleteRecursively()
    }
  }

  @Test
  fun heavyUseSeedFillsTheAppsHistoryTagsAndImageCache() {
    val scratch = Files.createTempDirectory("tessera-heavy-seed-test-").toFile()
    try {
      val filesDir = scratch.resolve("files")
      assertTrue(DemoQueueSeed.writeIfMissing(filesDir, QueueSeed(24, use = SeedUse.Heavy)))
      val files = TextFiles { name -> DiskTextFile(File(filesDir, name)) }
      val platform = desktopPlatformModule(CrashReports(InMemoryTextFile())) { null }
      val demo = demoModule(scratch.toOkioPath(), files, cacheHome = filesDir.toOkioPath())
      val koin = startKoin { modules(appModules(platform, listOf(demo))) }.koin

      val seen = koin.get<SeenStore>()
      runBlocking { seen.known.first { it } }
      assertEquals(SeenStore.LIMIT, seen.size)
      assertNotNull(seen.picture(seen.posts.last().id))
      assertEquals(5_000, koin.get<TagsRepository>().known.value.size)

      val tabs = koin.get<TabsController>().tabs.value
      val keptPosts = tabs.filter { it.kind == QueueKind.KeptPost }.map { it.top as Route.Post }
      assertEquals(24, keptPosts.size)
      val cache = assertNotNull(koin.get<ImageLoader>().diskCache)
      for (post in keptPosts) {
        val key = PostImage.cacheKey(assertNotNull(post.md5), Variant.Preview)
        assertNotNull(cache.openSnapshot(key), "no cached preview for ${post.id}").close()
      }
    } finally {
      scratch.deleteRecursively()
    }
  }

  @Test
  @TimeLimit(seconds = 40)
  fun heavySeedHasItsLaterSearchesInTheOrderTheAppPlacesThem() {
    val seeded = DemoQueueSeed.savedTabs(QueueSeed(24, use = SeedUse.Heavy), nowEpochSeconds = 1_700_000_000L).tabs
    val laterSources = seeded.takeLast(SeedUse.Heavy.laterSearches.size)
    val typed = laterSources.indices.filter { laterSources[it].foundOn == null }
    val runs = (typed + laterSources.size).zipWithNext(laterSources::subList)
    for (run in runs) {
      val app = TabsController()
      for (source in run) {
        source.foundOn?.let { found -> app.activate(app.tabs.value.first { it.top == Route.Grid(found.search) }.id) }
        app.open(source.routes, background = source.foundOn != null)
      }
      assertEquals(
        run.map { it.routes.single() to it.foundOn?.search },
        app.tabs.value.drop(1).map { it.top to it.foundOn?.search },
      )
    }
  }

  @Test
  fun restoringTheHeavySeedChangesNothingInItAndAddsItsFadedSources() = runTest {
    val seeded = DemoQueueSeed.savedTabs(QueueSeed(24, use = SeedUse.Heavy), nowEpochSeconds = 1_700_000_000L)
    val store = FileTabStateStore(InMemoryTextFile()).apply { save(seeded) }
    TabsController(store, TabsBackground(backgroundScope, StandardTestDispatcher(testScheduler)))
    delay(TabsController.SAVE_DELAY + 1.milliseconds)

    val saved = assertNotNull(store.load())
    assertEquals(seeded.tabs, saved.tabs.take(seeded.tabs.size))
    assertEquals(seeded.activeIndex, saved.activeIndex)
    assertEquals(
      seeded.faded.map { it.tabs.single().routes },
      saved.tabs.drop(seeded.tabs.size).map { it.routes },
    )
    assertTrue(saved.faded.isEmpty())
  }

  @Test
  @TimeLimit(seconds = 40)
  fun freshSeedAfterAHeavyOneKeepsNoneOfItsHistory() {
    val dir = Files.createTempDirectory("tessera-seed-use-").toFile()
    try {
      assertTrue(DemoQueueSeed.writeIfMissing(dir, QueueSeed(8, use = SeedUse.Heavy)))
      assertTrue(DemoQueueSeed.writeIfMissing(dir, QueueSeed(8)))
      val files = dir.walk().filter { it.isFile }.map { it.toRelativeString(dir) }.toSet()
      assertEquals(setOf(TABS_FILE_NAME, "demo-seed-media.txt"), files)
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test
  fun reseedKeepsMediaStoredInsideTheSeedFolder() {
    val dir = Files.createTempDirectory("tessera-seed-own-media-").toFile()
    try {
      val media = SeedMedia.External(populateRealMedia(dir.resolve("real-media")))
      assertTrue(DemoQueueSeed.writeIfMissing(dir, QueueSeed(8, use = SeedUse.Heavy)))
      assertTrue(DemoQueueSeed.writeIfMissing(dir, QueueSeed(8, media)))
      assertDoesNotThrow { SeedMedia.External(media.dir) }
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test
  fun reseedRefusesMediaInsideTheImageCacheItEmpties() {
    val dir = Files.createTempDirectory("tessera-seed-cached-media-").toFile()
    try {
      val media = SeedMedia.External(populateRealMedia(dir.resolve("cache/images/real-media")))
      assertFailsWith<IllegalArgumentException> { DemoQueueSeed.writeIfMissing(dir, QueueSeed(8, media)) }
      assertDoesNotThrow { SeedMedia.External(media.dir) }
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test
  fun realPostsCarryNonNullTagCounts() {
    for (post in DemoCatalogue.realPosts) {
      for (tag in post.tags) {
        assertNotNull(tag.postCount, "Expected non-null postCount for ${tag.searchName} on ${post.media}")
        assertTrue((tag.postCount ?: 0) > 0)
      }
    }
  }

  @Test
  fun writeIfMissingReseedsWhenMediaKindChanges() {
    val dir = Files.createTempDirectory("tessera-seed-mismatch-").toFile()
    val mediaDir = populateRealMedia(Files.createTempDirectory("tessera-seed-media-").toFile())
    try {
      assertTrue(
        DemoQueueSeed.writeIfMissing(dir, QueueSeed(8), nowEpochSeconds = 1_700_000_000L),
      )
      assertTrue(
        DemoQueueSeed.writeIfMissing(
          dir,
          QueueSeed(8, SeedMedia.External(mediaDir)),
          nowEpochSeconds = 1_700_000_100L,
        ),
      )
      val realLoaded = FileTabStateStore(DiskTextFile(dir.resolve(TABS_FILE_NAME))).load()
      assertNotNull(realLoaded)
      val realFirst = realLoaded.tabs.first { it.kind == QueueKind.KeptPost }.routes.single() as Route.Post
      assertTrue(realFirst.id.contains("real-"), "Expected real-* post after reseed, got ${realFirst.id}")

      assertTrue(
        DemoQueueSeed.writeIfMissing(dir, QueueSeed(8), nowEpochSeconds = 1_700_000_200L),
      )
      val bundledLoaded = FileTabStateStore(DiskTextFile(dir.resolve(TABS_FILE_NAME))).load()
      assertNotNull(bundledLoaded)
      val bundledFirst = bundledLoaded.tabs.first { it.kind == QueueKind.KeptPost }.routes.single() as Route.Post
      assertTrue(!bundledFirst.id.contains("real-"), "Expected bundled post after reseed, got ${bundledFirst.id}")

      assertTrue(
        DemoQueueSeed.writeIfMissing(dir, QueueSeed(16), nowEpochSeconds = 1_700_000_300L),
      )
      val resizedLoaded = FileTabStateStore(DiskTextFile(dir.resolve(TABS_FILE_NAME))).load()
      assertNotNull(resizedLoaded)
      assertEquals(16, resizedLoaded.tabs.count { it.kind == QueueKind.KeptPost })
    } finally {
      dir.deleteRecursively()
      mediaDir.deleteRecursively()
    }
  }

  @Test
  fun externalSeedMediaFailsLoudlyWhenDirOrFilesAreMissingOrEmpty() {
    val scratch = Files.createTempDirectory("tessera-seed-missing-").toFile()
    try {
      val missingDir = scratch.resolve("does-not-exist")
      val missingError = assertFailsWith<IllegalArgumentException> { SeedMedia.External(missingDir) }
      assertTrue(missingError.message.orEmpty().contains(missingDir.path))

      val partialDir = populateRealMedia(scratch.resolve("partial"))
      val removed = DemoCatalogue.realMediaFileNames.first()
      assertTrue(partialDir.resolve(removed).delete())
      val partialError = assertFailsWith<IllegalArgumentException> { SeedMedia.External(partialDir) }
      assertTrue(partialError.message.orEmpty().contains(removed))

      val emptyFileDir = populateRealMedia(scratch.resolve("empty-file"))
      val emptied = DemoCatalogue.realMediaFileNames.last()
      emptyFileDir.resolve(emptied).writeBytes(ByteArray(0))
      val emptyError = assertFailsWith<IllegalArgumentException> { SeedMedia.External(emptyFileDir) }
      assertTrue(emptyError.message.orEmpty().contains(emptied))
    } finally {
      scratch.deleteRecursively()
    }
  }

  @Test
  fun externalSeedMediaRejectsDirInsidePurgeableCacheRoot() {
    val scratch = Files.createTempDirectory("tessera-seed-cache-").toFile()
    try {
      val cacheDir = scratch.resolve("cache").apply { mkdirs() }
      val insideCache = populateRealMedia(cacheDir.resolve("real-media"))
      val insideError = assertFailsWith<IllegalArgumentException> {
        SeedMedia.External.outside(insideCache, purgeableRoot = cacheDir)
      }
      assertTrue(insideError.message.orEmpty().contains(cacheDir.path))

      val traversedIntoCache = File(scratch.resolve("files"), "../cache/real-media")
      assertFailsWith<IllegalArgumentException> {
        SeedMedia.External.outside(traversedIntoCache, purgeableRoot = cacheDir)
      }

      val outsideFiles = populateRealMedia(scratch.resolve("files/real-media"))
      assertDoesNotThrow { SeedMedia.External.outside(outsideFiles, purgeableRoot = cacheDir) }

      val siblingWithPrefix = populateRealMedia(scratch.resolve("cache-other/real-media"))
      assertDoesNotThrow { SeedMedia.External.outside(siblingWithPrefix, purgeableRoot = cacheDir) }
    } finally {
      scratch.deleteRecursively()
    }
  }

  private fun populateRealMedia(dir: File): File {
    dir.mkdirs()
    for (name in DemoCatalogue.realMediaFileNames) {
      dir.resolve(name).writeBytes(byteArrayOf(1))
    }
    return dir
  }
}
