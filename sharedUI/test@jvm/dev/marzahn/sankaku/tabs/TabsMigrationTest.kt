package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.DiskTextFile
import dev.marzahn.sankaku.data.GridPlace
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.TextFile
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.queue.SessionId
import java.io.File
import java.nio.file.Files
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class TabsMigrationTest {
  private val now = Instant.parse("2026-11-01T12:00:00Z")
  private val clock = object : Clock {
    override fun now() = now
  }

  private fun route(route: Route) = Json.encodeToString(Route.serializer(), route)

  private fun v1File(count: Int, active: Int): String {
    val tabs = (0 until count).map { i ->
      val id = "t$i"
      when (i % 5) {
        0 ->
          """{"id":"$id","routes":[${route(Route.Grid(listOf("tag_$i")))}],"place":{"post":"p$i","cursor":"c$i",""" +
            """"page":${i % 7 + 2},"time":${1_700_000_000 + i}}}"""
        1 ->
          """{"id":"$id","routes":[${route(Route.Grid(listOf("tag_${i - 1}"), at = "p$i"))},""" +
            """${route(Route.Post("p$i", "m$i", listOf("tag_${i - 1}"), "Post $i"))}],"block":"t${i - 1}"}"""
        2 -> """{"id":"$id","routes":[${route(Route.Post("q$i", null, listOf("tag_${i - 2}")))}],"block":"t${i - 2}"}"""
        3 -> """{"id":"$id","routes":[${route(Route.Grid(listOf("feed:following")))}]}"""
        else ->
          """{"id":"$id","routes":[${route(Route.Grid(emptyList()))},""" +
            """${route(Route.Grid(listOf("order:popularity", "tag_$i")))}],"place":{"post":"p$i"}}"""
      }
    }
    return """{"activeIndex":$active,"tabs":[${tabs.joinToString(",")}]}"""
  }

  private val Route.kindName get() = queueKind(this)

  @Test
  fun a170TabV1FileMigratesWholeAndWritesItsBackup() {
    val v1 = v1File(170, active = 123)
    val file = InMemoryTextFile(v1)
    val backup = InMemoryTextFile()
    val store = FileTabStateStore(file, backup, clock = clock)
    val before = Json.decodeFromString(SavedTabs.serializer(), v1)

    val controller = TabsController(store, clock = clock)
    val migrated = controller.saved()

    val queued = before.tabs
    assertEquals(170, controller.tabs.value.size)
    assertEquals(queued.indexOfFirst { it.id == before.tabs[before.activeIndex].id }, migrated.activeIndex)
    assertEquals(controller.tabs.value[migrated.activeIndex].id, controller.active.value)
    assertEquals(queued.map { it.id }, migrated.tabs.map { it.id })
    assertEquals(
      queued.map { tab -> tab.routes.takeIf { it.last() !is Route.Post } ?: listOf(tab.routes.last()) },
      migrated.tabs.map { it.routes },
    )
    assertEquals(queued.map { it.block }, migrated.tabs.map { it.block })
    assertEquals(queued.map { it.place }, migrated.tabs.map { it.place })
    assertTrue(migrated.tabs.count { it.block != null } > 60)
    assertTrue(migrated.tabs.count { it.place?.cursor != null } > 30)
    assertEquals(queued.map { it.routes.last().kindName }, migrated.tabs.map { it.kind })
    assertEquals(
      setOf(QueueKind.Source, QueueKind.KeptPost, QueueKind.Feed),
      migrated.tabs.mapNotNull { it.kind }.toSet(),
    )
    assertTrue(migrated.tabs.all { it.touched == now.epochSeconds })
    assertTrue(migrated.tabs.all { it.addedIn == SessionId.EARLIER.value })
    assertEquals(
      migrated.tabs.map { if (it.kind == QueueKind.KeptPost) now.epochSeconds else null },
      migrated.tabs.map { it.keptAt },
    )
    assertEquals(SavedTabs.VERSION, migrated.version)
    assertEquals(v1, file.read())
    assertNull(backup.read())

    store.save(migrated)

    assertEquals(v1, backup.read())
    assertNotEquals(v1, file.read())
    val reloaded = FileTabStateStore(file, backup, clock = clock).load()
    assertEquals(migrated, reloaded)
    val again = TabsController(RecordingTabStateStore(reloaded), clock = clock).saved()
    assertEquals(migrated.copy(session = again.session), again)
    store.save(migrated)
    assertEquals(v1, backup.read())
  }

  @Test
  fun aV2FileLeavesOutWhatIsNull() {
    val file = InMemoryTextFile(v1File(5, active = 0))
    val store = FileTabStateStore(file, clock = clock)
    store.save(TabsController(store, clock = clock).saved())

    val root = Json.parseToJsonElement(file.read()!!).jsonObject
    val tabs = root.getValue("tabs").jsonArray.map { it.jsonObject }

    assertEquals("2", root["version"].toString())
    assertTrue("session" in root)
    assertEquals(setOf("id", "routes", "place", "kind", "touched", "addedIn"), tabs[0].keys)
    assertEquals(setOf("id", "routes", "kind", "touched", "addedIn"), tabs[3].keys)
    assertEquals(setOf("id", "routes", "block", "kind", "touched", "addedIn", "keptAt"), tabs[2].keys)
  }

  @Test
  fun anUnreadableV2FileIsMovedAsideAndTheAppStartsWithOneBrowseTab() {
    val text = """{"version":2,"activeIndex":0,"tabs":[{"id":"x","routes":[{"type":"Gone"}]}]}"""
    val file = InMemoryTextFile(text)
    val broken = InMemoryTextFile()

    val controller = TabsController(FileTabStateStore(file, broken = broken, clock = clock), clock = clock)

    assertEquals(listOf(listOf<Route>(Route.Grid(emptyList()))), controller.tabs.value.map { it.backStack.toList() })
    assertEquals(text, broken.read())
  }

  @Test
  fun aBrokenFileThatCannotBeMovedAsideIsNeverOverwritten() {
    val text = "{not json"
    val file = InMemoryTextFile(text)
    val broken = object : TextFile {
      override val name = "tabs.json.broken"

      override fun read(): String? = null

      override fun write(text: String) = throw java.io.IOException("disk full")

      override fun delete() = Unit
    }

    val controller = TabsController(FileTabStateStore(file, broken = broken, clock = clock), clock = clock)
    assertFailsWith<java.io.IOException> {
      FileTabStateStore(file, broken = broken).also { it.load() }.save(controller.saved())
    }

    assertEquals(1, controller.tabs.value.size)
    assertEquals(text, file.read())
  }

  @Test
  fun aBackupThatFailsOnceIsMadeByTheNextSaveAndTheSaverKeepsGoing() = runTest {
    val v1 = v1File(5, active = 0)
    val file = InMemoryTextFile(v1)
    var fail = true
    val backup = object : TextFile {
      override val name = "tabs.v1.bak"

      var text: String? = null

      override fun read() = text

      override fun write(text: String) {
        if (fail) throw java.io.IOException("disk full")
        this.text = text
      }

      override fun delete() = Unit
    }
    val controller = TabsController(
      FileTabStateStore(file, backup, clock = clock),
      inTheBackgroundOnTheTestThread(),
      clock,
    )
    runCurrent()

    controller.open(Route.Grid(listOf("first")), background = true)
    Snapshot.sendApplyNotifications()
    advanceTimeBy(TabsController.SAVE_DELAY + 100.milliseconds)
    assertEquals(v1, file.read())
    assertNull(backup.text)

    fail = false
    controller.open(Route.Grid(listOf("second")), background = true)
    Snapshot.sendApplyNotifications()
    advanceTimeBy(TabsController.SAVE_DELAY + 100.milliseconds)

    assertEquals(v1, backup.text)
    assertEquals(7, FileTabStateStore(file).load()!!.tabs.size)
  }

  @Test
  fun aCorruptOrNewerFileIsMovedAsideToo() {
    listOf("{not json", """{"version":3,"activeIndex":0,"tabs":[]}""", """{"activeIndex":"x"}""").forEach { text ->
      val broken = InMemoryTextFile()

      assertNull(FileTabStateStore(InMemoryTextFile(text), broken = broken).load(), text)
      assertEquals(text, broken.read(), text)
    }
  }

  @Test
  fun anEmptyFileIsNothingSavedAndNothingIsMoved() {
    val broken = InMemoryTextFile()

    assertNull(FileTabStateStore(InMemoryTextFile("{}"), broken = broken).load())
    assertNull(broken.read())
  }

  @Test
  fun clearingAMigratedFileStillKeepsItsBackup() {
    val v1 = v1File(3, active = 0)
    val backup = InMemoryTextFile()
    val store = FileTabStateStore(InMemoryTextFile(v1), backup, clock = clock)
    store.load()

    store.clear()

    assertEquals(v1, backup.read())
  }

  @Test
  fun clearEverythingsBackupWipeDeletesTheCopies() {
    val backup = InMemoryTextFile("v1")
    val broken = InMemoryTextFile("broken")

    FileTabStateStore(InMemoryTextFile(), backup, broken).clearBackups()

    assertNull(backup.read())
    assertNull(broken.read())
  }

  @Test
  fun laterTabsGoRightAfterTheCurrentMigratedOneInOpeningOrder() {
    val controller = TabsController(
      FileTabStateStore(InMemoryTextFile(v1File(10, active = 4)), clock = clock),
      clock = clock,
    )
    val current = controller.tabs.value.indexOf(controller.activeTab)

    controller.open(Route.Grid(listOf("new_search")), background = true)
    controller.open(Route.Grid(listOf("newer_search")), background = true)

    val after = controller.tabs.value.subList(current + 1, current + 3)
    assertEquals(listOf("New Search", "Newer Search"), after.map { it.title })
    assertEquals(controller.sessions.current, after.last().addedIn)
    assertEquals(SessionId.EARLIER, controller.tabs.value[0].addedIn)
  }

  @Test
  fun theSessionIdIsSaved() {
    val controller = TabsController(clock = clock)

    assertEquals(controller.sessions.current.value, controller.saved().session)
    assertEquals(controller.sessions.current.value, controller.saved().tabs.single().addedIn)
  }

  @Test
  fun aPlaceSurvivesTheRoundTrip() {
    val place = GridPlace("p1", "c1", 3, 1_700_000_000)
    val file = InMemoryTextFile()
    val store = FileTabStateStore(file)
    store.save(SavedTabs(0, listOf(SavedTab("a", listOf(Route.Grid(listOf("x"))), place = place))))

    assertEquals(place, store.load()!!.tabs.single().place)
  }

  @Test
  fun saveWritesTheExactSameBytesAsTodaysV2FixtureAndLoadReadsIt() {
    val fixture =
      """{"activeIndex":1,"tabs":[{"id":"s1","routes":[{"type":"dev.marzahn.sankaku.Route.Grid",""" +
        """"tags":["artist_a"]}],""" +
        """"place":{"post":"p10","cursor":"cur10","page":2,"time":1700000100},"kind":"source",""" +
        """"touched":1762000000,"addedIn":"sess-1","mosaic":[{"md5":"m10","rating":"s"}],"posts":42,""" +
        """"refines":["landscape"]},{"id":"k1","routes":[{"type":"dev.marzahn.sankaku.Route.Post",""" +
        """"id":"p10","md5":"m10","originTags":["artist_a"],"label":"Post 10","rating":"s"}],""" +
        """"block":"s1","kind":"post","touched":1762000005,"addedIn":"sess-1","keptAt":1762000001,""" +
        """"title":"Monochrome","openedFrom":"s1","later":true}],"version":2,"session":"sess-1",""" +
        """"returns":{"s1":"k1"},"jumps":[{"to":"k1","from":"s1","moved":true}],"closed":[{"at":1762000002,""" +
        """"members":[{"index":2,"routes":[{"type":"dev.marzahn.sankaku.Route.Grid","tags":["artist_b"]}],""" +
        """"id":"c1","addedIn":"sess-1","place":{"post":"p20"},"gridTouched":true,"wayBack":"s1"}],""" +
        """"active":0,"keptStay":1,"handedOver":{"to":"s1","from":"c1"}}]}"""
    val file = InMemoryTextFile(fixture)
    val backup = InMemoryTextFile()
    val broken = InMemoryTextFile()
    val store = FileTabStateStore(file, backup = backup, broken = broken, clock = clock)

    val loaded = store.load()!!
    val out = InMemoryTextFile()
    FileTabStateStore(out, clock = clock).save(loaded)

    assertEquals(fixture, out.read())
    assertNull(backup.read())
    assertNull(broken.read())
  }

  @Test
  fun saving5000TabsToDiskMatchesOldEncodeToStringByteForByte() {
    val dir = Files.createTempDirectory("tabs-store-disk-test").toFile()
    try {
      val tabs = (0 until 5_000).map { i ->
        val block = "block-${i / 250}"
        if (i % 250 == 0) {
          SavedTab(
            id = block,
            routes = listOf(Route.Grid(listOf("tag_$i", "landscape"))),
            block = block,
            place = GridPlace("p$i", "c$i", page = 2, time = 1_700_000_000L + i),
            kind = QueueKind.Source,
            touched = now.epochSeconds - i,
            addedIn = SessionId.EARLIER.value,
            mosaic = listOf(QueueThumb("m$i", "s")),
            posts = 250,
            refines = listOf("blue_sky"),
          )
        } else {
          SavedTab(
            id = "post-$i",
            routes = listOf(
              Route.Post("p$i", i.toString().padStart(32, '0'), listOf("tag_${i / 250}"), "Post $i — α", "s"),
            ),
            block = block,
            kind = QueueKind.KeptPost,
            touched = now.epochSeconds - i,
            addedIn = SessionId.EARLIER.value,
            keptAt = now.epochSeconds - i,
            title = if (i % 10 == 0) "Title $i" else null,
            later = if (i % 7 == 0) true else null,
          )
        }
      }
      val saved = SavedTabs(
        activeIndex = 42,
        tabs = tabs,
        version = SavedTabs.VERSION,
        session = SessionId.EARLIER.value,
        returns = mapOf("block-0" to "post-1"),
        jumps = listOf(SavedJump(to = "post-1", from = "block-0", moved = true)),
      )

      val target = File(dir, "tabs.json")
      val diskStore = FileTabStateStore(DiskTextFile(target), clock = clock)
      diskStore.save(saved)

      val memoryFile = InMemoryTextFile()
      FileTabStateStore(memoryFile, clock = clock).save(saved)
      val expected = memoryFile.read()!!.toByteArray(Charsets.UTF_8)

      assertContentEquals(expected, target.readBytes())
      assertEquals(saved, diskStore.load())
    } finally {
      dir.deleteRecursively()
    }
  }
}
