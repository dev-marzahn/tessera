package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.data.GridPlace
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.features.grid.keptItemOf
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.queue.SessionId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import org.junit.jupiter.api.Tag

@Tag("queue")
class DormantTabsTest {
  @Test
  fun aTabLeftLongEnoughToReturnToPlainDataKeepsItsRouteScrollBackStackAndMarks() {
    var now = Instant.parse("2026-12-01T12:00:00Z")
    val clock = object : Clock {
      override fun now() = now
    }
    val controller = TabsController(clock = clock)

    val firstGrid = Route.Grid(listOf("artist_a"))
    val secondGrid = Route.Grid(listOf("artist_a", "blue_sky"))
    val place = GridPlace(post = "p42", cursor = "c42", page = 3, time = 1_700_000_042L, index = 7)
    val mosaic = QueueMosaic(listOf(QueueThumb("m1", "s"), QueueThumb("m2", "s")), posts = 12)
    val preview = SourcePreview(listOf(QueueThumb("m3", "s")), about = 99, loaded = 10, ended = false, g = true)

    controller.open(firstGrid, background = false)
    val source = controller.activeTab
    source.push(secondGrid)
    source.reportPlace(secondGrid, place)
    source.reportMosaic(secondGrid, mosaic)
    source.reportPreview(secondGrid, preview)
    source.markTouched(secondGrid)

    val keptPostRoute = Route.Post("p100", "m100", listOf("artist_a"), rating = "s")
    controller.openLone(keptPostRoute)
    val keptPost = controller.activeTab
    val keptAtBefore = keptPost.keptAt
    controller.loadedTitle(keptPostRoute, "Sky study")
    now += 10.seconds
    controller.movedOn()

    repeat(20) { i ->
      now += 1.seconds
      controller.open(Route.Grid(listOf("other_$i")), background = false)
    }

    assertFalse(source.isLive)
    assertFalse(keptPost.isLive)

    controller.activate(source.id)
    assertTrue(source.isLive)
    assertEquals(listOf<Route>(firstGrid, secondGrid), source.backStack.toList())
    assertEquals(secondGrid, source.top)
    assertEquals(place, source.place)
    assertEquals(mosaic, source.mosaic)
    assertEquals(preview, source.preview)
    assertTrue(source.topIsTouchedGrid)

    controller.activate(keptPost.id)
    assertTrue(keptPost.isLive)
    assertEquals(listOf<Route>(keptPostRoute), keptPost.backStack.toList())
    assertEquals(keptPostRoute, keptPost.top)
    assertEquals(keptAtBefore, keptPost.keptAt)
    assertTrue(keptPost.later)
    assertEquals("Sky study", keptPost.loadedTitle)
    assertEquals("Sky study", keptPost.title)

    val seen = SeenStore(InMemoryTextFile(), clock = clock)
    assertFalse(keptPost.seenSinceKept(seen))
    now += 5.seconds
    seen.record("p100", "m100")
    assertTrue(keptPost.seenSinceKept(seen))
  }

  @Test
  fun tenThousandTabsKeepLiveTabStatesBelowTwentyAcrossSwipesAndJumps() {
    val saved = buildTenThousandTabs()
    val controller = TabsController(RecordingTabStateStore(saved))

    assertEquals(10_040, controller.tabs.value.size)
    assertLiveCountBelowLimit(controller)

    repeat(500) {
      assertTrue(controller.next())
      assertLiveCountBelowLimit(controller)
    }

    controller.jumpTo(controller.tabs.value[5_000].id)
    assertLiveCountBelowLimit(controller)

    repeat(200) {
      assertTrue(controller.next())
      assertLiveCountBelowLimit(controller)
    }

    repeat(100) {
      assertTrue(controller.previous())
      assertLiveCountBelowLimit(controller)
    }

    controller.jumpTo(controller.tabs.value[9_990].id)
    assertLiveCountBelowLimit(controller)
  }

  @Test
  fun tabsJsonIsByteForByteIdenticalWithDormantAndRepassivatedTabs() {
    val now = Instant.parse("2026-12-01T12:00:00Z")
    val clock = object : Clock {
      override fun now() = now
    }
    val baseline = richBaselineTabs(now)

    val expectedFile = InMemoryTextFile()
    FileTabStateStore(expectedFile, clock = clock).save(baseline)
    val expectedBytes = expectedFile.read()!!

    val controller = TabsController(FileTabStateStore(InMemoryTextFile(expectedBytes), clock = clock), clock = clock)
    assertFalse(controller.tabs.value[3].isLive)
    assertFalse(controller.tabs.value[4].isLive)

    val initialOut = InMemoryTextFile()
    FileTabStateStore(initialOut, clock = clock).save(controller.saved())
    assertEquals(expectedBytes, initialOut.read())

    val tab4 = controller.tabs.value[4]
    tab4.materialize()
    assertTrue(tab4.isLive)
    tab4.passivate()
    assertFalse(tab4.isLive)

    val afterRoundTrip = InMemoryTextFile()
    FileTabStateStore(afterRoundTrip, clock = clock).save(controller.saved())
    assertEquals(expectedBytes, afterRoundTrip.read())
  }

  @Test
  fun passivateKeepsSubSecondInstantsAndGridTouchedUnderPlace() {
    var now = Instant.parse("2026-12-01T12:00:00.600Z")
    val clock = object : Clock {
      override fun now() = now
    }
    val controller = TabsController(clock = clock)

    val grid = Route.Grid(listOf("artist_sub"))
    val place = GridPlace(post = "p1", cursor = "c1", page = 1, time = 1_700_000_001L, index = 2)
    controller.open(grid, background = false)
    val gridTab = controller.activeTab
    gridTab.reportPlace(grid, place)
    gridTab.markTouched(grid)

    val postRoute = Route.Post("p_sub", "m_sub", listOf("artist_sub"), rating = "s")
    controller.openLone(postRoute)
    val postTab = controller.activeTab
    val keptAtBefore = postTab.keptAt
    val touchedBefore = postTab.touched

    repeat(12) { i ->
      now += 100.milliseconds
      controller.open(Route.Grid(listOf("away_$i")), background = false)
    }

    assertFalse(gridTab.isLive)
    assertFalse(postTab.isLive)
    assertEquals(keptAtBefore, postTab.keptAt)
    assertEquals(touchedBefore, postTab.touched)

    postTab.materialize()
    assertEquals(keptAtBefore, postTab.keptAt)
    assertEquals(touchedBefore, postTab.touched)

    controller.activate(postTab.id)
    assertEquals(keptAtBefore, postTab.keptAt)

    val seen = SeenStore(
      InMemoryTextFile(),
      clock = object : Clock {
        override fun now() = Instant.parse("2026-12-01T12:00:00.200Z")
      },
    )
    seen.record("p_sub", "m_sub")
    assertFalse(postTab.seenSinceKept(seen))

    controller.activate(gridTab.id)
    gridTab.reportPlace(grid, null)
    assertTrue(gridTab.isTouched(grid))
    assertTrue(gridTab.topIsTouchedGrid)
  }

  @Test
  fun olderSnapshotReadsDormantTabAfterItMaterializes() {
    val saved = buildTenThousandTabs()
    val controller = TabsController(RecordingTabStateStore(saved))
    val dormant = controller.tabs.value[500]
    assertFalse(dormant.isLive)

    val base = Snapshot.global { Snapshot.takeSnapshot() }
    try {
      dormant.materialize()
      assertTrue(dormant.isLive)
      val form = base.enter { dormant.savedForm }
      assertEquals(dormant.id.value, form.id)
    } finally {
      base.dispose()
    }
  }

  @Test
  fun readOnlyTabQueriesDoNotMaterializeDormantTabs() {
    val saved = buildTenThousandTabs()
    val controller = TabsController(RecordingTabStateStore(saved))
    val initialLive = controller.liveTabCount
    assertTrue(initialLive in 1 until 20)

    val found = keptItemOf(
      PostDto(id = "p-9999", md5 = "m-9999", rating = "s", status = "active"),
      controller.tabs.value,
    )
    assertNotNull(found)
    assertEquals("post-9999", found.id.value)

    for (tab in controller.tabs.value) {
      originText(tab)
      tab.aloneInItsTab(posts = true)
    }

    assertEquals(initialLive, controller.liveTabCount)
    assertTrue(controller.tabs.value.count { it.isLive } < 20)
  }

  @Test
  fun dormantTabRulesMatchLiveForTouchedGridAndPushPop() {
    val controller = TabsController()
    val grid = Route.Grid(listOf("dormant_grid"))
    val place = GridPlace(post = "p9", cursor = "c9", page = 2, time = 1_700_000_009L, index = 3)
    val mosaic = QueueMosaic(listOf(QueueThumb("m9", "s")), posts = 7)
    val preview = SourcePreview(listOf(QueueThumb("m8", "s")), about = 7, loaded = 7, ended = true, g = true)

    controller.open(grid, background = false)
    val tab = controller.activeTab
    repeat(12) { i -> controller.open(Route.Grid(listOf("other_$i")), background = false) }
    assertFalse(tab.isLive)

    tab.reportPlace(grid, place)
    tab.reportMosaic(grid, mosaic)
    tab.reportPreview(grid, preview)
    tab.markTouched(grid)
    tab.reportPlace(grid, null)
    assertTrue(tab.isTouched(grid))

    tab.reportPlace(grid, place)
    tab.push(Route.Post("p9", "m9", listOf("dormant_grid"), rating = "s"))
    tab.pop()
    assertEquals(place, tab.place)
    assertEquals(mosaic, tab.mosaic)
    assertEquals(preview, tab.preview)
    assertTrue(tab.isTouched(grid))
  }

  @Test
  fun dormantTabMutationInvalidatesOnlyThatTabObserver() {
    val saved = buildTenThousandTabs()
    val controller = TabsController(RecordingTabStateStore(saved))
    val target = controller.tabs.value[500]
    val unrelated = controller.tabs.value[501]
    assertFalse(target.isLive)
    assertFalse(unrelated.isLive)

    val targetReads = mutableSetOf<Any>()
    val unrelatedReads = mutableSetOf<Any>()
    Snapshot.observe(readObserver = { targetReads += it }) { target.later }
    Snapshot.observe(readObserver = { unrelatedReads += it }) { unrelated.later }

    val changed = mutableSetOf<Any>()
    val handle = Snapshot.registerApplyObserver { applied, _ -> changed.addAll(applied) }
    try {
      Snapshot.withMutableSnapshot { target.markLater() }
    } finally {
      handle.dispose()
    }

    assertTrue(target.later)
    assertTrue(targetReads.any { it in changed })
    assertTrue(unrelatedReads.none { it in changed })
  }

  @Test
  fun drivenControllerMatchesBaseBranchGoldenJsonByteForByte() {
    var now = Instant.parse("2026-12-01T12:00:00.600Z")
    val clock = object : Clock {
      override fun now() = now
    }
    val controller = TabsController(clock = clock, zone = { TimeZone.UTC })

    val sourceGrid = Route.Grid(listOf("artist_a"))
    controller.open(sourceGrid, background = false)
    val source = controller.activeTab
    val pushedGrid = Route.Grid(listOf("artist_a", "sky"))
    source.push(pushedGrid)
    source.reportPlace(pushedGrid, GridPlace("p1", "c1", 2, 1_700_000_001L, 4))
    source.reportMosaic(pushedGrid, QueueMosaic(listOf(QueueThumb("m1", "s")), posts = 42))
    source.reportPreview(
      pushedGrid,
      SourcePreview(listOf(QueueThumb("m2", "s")), about = 42, loaded = 5, ended = false, g = true),
    )
    source.markTouched(pushedGrid)

    now += 10.seconds
    val keptRoute = Route.Post("p10", "m10", listOf("artist_a"), rating = "s")
    controller.openLone(keptRoute)
    val kept = controller.activeTab
    controller.loadedTitle(keptRoute, "Evening sky")
    now += 10.seconds
    controller.movedOn()

    now += 10.seconds
    val settingGrid = Route.Grid(listOf("artist_b"))
    controller.open(settingGrid, background = false)
    val settingTab = controller.activeTab
    settingTab.markTouched(settingGrid)
    settingTab.changeSetting(Route.Grid(listOf("order:popularity", "artist_b")))

    val expectedGolden = drivenControllerGoldenJson()
    val beforePassivate = normalizedTabsJson(controller, clock)
    assertEquals(expectedGolden, beforePassivate)

    source.passivate()
    kept.passivate()
    settingTab.passivate()
    assertFalse(source.isLive)
    assertFalse(kept.isLive)
    assertFalse(settingTab.isLive)
    assertEquals(expectedGolden, normalizedTabsJson(controller, clock))

    source.materialize()
    kept.materialize()
    settingTab.materialize()
    assertEquals(expectedGolden, normalizedTabsJson(controller, clock))
  }

  @Test
  fun passivateKeepsCoveringRoutesAcrossDormantRoundTrip() {
    val controller = TabsController()
    val grid = Route.Grid(listOf("covered_grid"))
    controller.open(grid, background = false)
    val tab = controller.activeTab
    tab.coverChrome(grid, true)
    assertTrue(tab.chromeCovered)

    repeat(12) { i -> controller.open(Route.Grid(listOf("other_$i")), background = false) }
    assertFalse(tab.isLive)
    assertTrue(tab.chromeCovered)

    controller.activate(tab.id)
    assertTrue(tab.isLive)
    assertTrue(tab.chromeCovered)

    tab.clear()
    assertFalse(tab.chromeCovered)
  }

  @Test
  fun activeTabBackStackReadsWriteNoSnapshotStateAfterActivation() {
    val saved = buildTenThousandTabs()
    val controller = TabsController(RecordingTabStateStore(saved))
    val target = controller.tabs.value[5_000]
    assertFalse(target.isLive)

    controller.jumpTo(target.id)
    assertTrue(controller.activeTab.isLive)

    val writes = mutableSetOf<Any>()
    Snapshot.observe(writeObserver = { writes += it }) { controller.activeTab.backStack }
    assertTrue(writes.isEmpty())
  }

  @OptIn(ExperimentalTestApi::class)
  @Test
  @Tag("heavy")
  fun queueSwipeCoordinatesSlotClearsOnDispose() = runComposeUiTest {
    var shown by mutableStateOf(true)
    var slot: CoordinatesSlot? = null
    setContent {
      if (shown) {
        val current = rememberCoordinatesSlot()
        slot = current
        Box(Modifier.size(100.dp).onGloballyPositioned { current.coordinates = it })
      }
    }
    waitForIdle()
    val captured = assertNotNull(slot)
    assertNotNull(captured.coordinates)

    shown = false
    waitForIdle()
    assertNull(captured.coordinates)
  }

  private fun normalizedTabsJson(controller: TabsController, clock: Clock): String {
    val file = InMemoryTextFile()
    FileTabStateStore(file, clock = clock).save(controller.saved())
    var json = file.read()!!.replace(controller.sessions.current.value, "session-0")
    controller.tabs.value.forEachIndexed { index, tab ->
      json = json.replace(tab.id.value, "tab-$index")
    }
    return json
  }

  private fun drivenControllerGoldenJson(): String =
    """{"activeIndex":3,"tabs":[""" +
      """{"id":"tab-0","routes":[{"type":"dev.marzahn.sankaku.Route.Grid","tags":[]}],"kind":"source",""" +
      """"touched":1796126400,"addedIn":"session-0"},""" +
      """{"id":"tab-1","routes":[{"type":"dev.marzahn.sankaku.Route.Grid","tags":["artist_a"]},""" +
      """{"type":"dev.marzahn.sankaku.Route.Grid","tags":["artist_a","sky"]}],""" +
      """"place":{"post":"p1","cursor":"c1","page":2,"time":1700000001,"index":4},""" +
      """"kind":"source","touched":1796126400,"addedIn":"session-0",""" +
      """"mosaic":[{"md5":"m1","rating":"s"}],"posts":42,""" +
      """"preview":{"thumbs":[{"md5":"m2","rating":"s"}],"about":42,"loaded":5,"g":true}},""" +
      """{"id":"tab-2","routes":[{"type":"dev.marzahn.sankaku.Route.Post","id":"p10","md5":"m10",""" +
      """"originTags":["artist_a"],"rating":"s"}],"block":"tab-1","kind":"post",""" +
      """"touched":1796126410,"addedIn":"session-0","keptAt":1796126410,""" +
      """"title":"Evening sky","openedFrom":"tab-1","later":true},""" +
      """{"id":"tab-3","routes":[{"type":"dev.marzahn.sankaku.Route.Grid","tags":["order:popularity","artist_b"]}],""" +
      """"kind":"source","touched":1796126430,"addedIn":"session-0","gridTouched":true,""" +
      """"foundOn":{"search":["artist_a","sky"],"way":"Post","at":1796126430}}],""" +
      """"version":2,"session":"session-0"}"""

  private fun richBaselineTabs(now: Instant) = SavedTabs(
    activeIndex = 0,
    tabs = listOf(
      SavedTab(
        id = "source-0",
        routes = listOf(Route.Grid(listOf("artist_0")), Route.Grid(listOf("artist_0", "sky"))),
        place = GridPlace("p1", "c1", 2, 1_700_000_000L, 4),
        kind = QueueKind.Source,
        touched = now.epochSeconds,
        addedIn = SessionId.EARLIER.value,
        mosaic = listOf(QueueThumb("m1", "s")),
        posts = 42,
        preview = SourcePreview(listOf(QueueThumb("m2", "s")), about = 42, loaded = 5, ended = false, g = true),
        refines = listOf("artist_0"),
        foundOn = FoundOn(listOf("tag_a"), FindWay.Post, 1_700_000_001L),
      ),
      SavedTab(
        id = "post-1",
        routes = listOf(Route.Post("p1", "m1", listOf("artist_0"), rating = "s")),
        block = "source-0",
        kind = QueueKind.KeptPost,
        touched = now.epochSeconds - 10,
        addedIn = SessionId.EARLIER.value,
        keptAt = now.epochSeconds - 10,
        title = "First post",
        later = true,
      ),
      SavedTab(
        id = "source-2",
        routes = listOf(Route.Grid(listOf("artist_2"))),
        kind = QueueKind.Source,
        touched = now.epochSeconds - 20,
        addedIn = SessionId.EARLIER.value,
        gridTouched = true,
      ),
      SavedTab(
        id = "post-3",
        routes = listOf(Route.Post("p3", "m3", listOf("artist_old"), label = "Labelled", rating = "s")),
        block = "gone-block",
        kind = QueueKind.KeptPost,
        touched = now.epochSeconds - 30,
        addedIn = SessionId.EARLIER.value,
        keptAt = now.epochSeconds - 30,
        closedSource = listOf("artist_old"),
      ),
      SavedTab(
        id = "book-4",
        routes = listOf(Route.Book("b4", title = "Book 4", cover = "mc4", rating = "s")),
        block = "source-2",
        kind = QueueKind.KeptBook,
        touched = now.epochSeconds - 40,
        addedIn = SessionId.EARLIER.value,
        keptAt = now.epochSeconds - 40,
      ),
    ),
    version = SavedTabs.VERSION,
    session = SessionId.EARLIER.value,
  )

  private fun assertLiveCountBelowLimit(controller: TabsController) {
    val actualLive = controller.tabs.value.count { it.isLive }
    assertEquals(actualLive, controller.liveTabCount)
    assertTrue(actualLive in 1 until 20, "expected 1..19 live tabs, got $actualLive")
  }

  private fun buildTenThousandTabs(): SavedTabs {
    val now = 1_700_000_000L
    val tabs = ArrayList<SavedTab>(10_040)
    for (i in 0 until 10_000) {
      val blockIndex = i / 250
      val blockId = "source-$blockIndex"
      val tags = listOf("tag_${blockIndex % 10}")
      if (i % 250 == 0) {
        tabs += SavedTab(
          id = blockId,
          routes = listOf(Route.Grid(tags)),
          block = blockId,
          kind = QueueKind.Source,
          touched = now - blockIndex,
          addedIn = SessionId.EARLIER.value,
        )
      }
      tabs += SavedTab(
        id = "post-$i",
        routes = listOf(Route.Post("p-$i", "m-$i", tags, label = "Post $i", rating = "s")),
        block = blockId,
        kind = QueueKind.KeptPost,
        touched = now - i,
        addedIn = SessionId.EARLIER.value,
        keptAt = now - i,
      )
    }
    return SavedTabs(activeIndex = 1, tabs = tabs, version = SavedTabs.VERSION, session = SessionId.EARLIER.value)
  }
}
