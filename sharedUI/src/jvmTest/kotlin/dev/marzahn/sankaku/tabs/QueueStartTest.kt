package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.data.StartOn
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class QueueStartTest {
  private val time = TestTimeSource()
  private val tabs = TabsController().apply { open(Route.Grid(listOf("a")), background = false) }
  private val privacy = PrivacySettings(InMemoryTextFile())
  private val start = queueStart(tabs, privacy, time)

  private fun titles() = tabs.tabs.value.map { it.title }

  @Test
  fun aLaunchOpensTheQueuePageAndChangesNothingInTheQueue() {
    start.launched()

    assertTrue(start.pageOpen)
    assertEquals(listOf("Browse", "A"), titles())
    assertEquals("A", tabs.activeTab.title)
  }

  @Test
  fun aLaunchOnBrowseShowsTheBrowseGridInFrontOfTheCurrentBlock() {
    privacy.setStartOn(StartOn.Browse)
    tabs.open(Route.Grid(listOf("b")), background = false)

    start.launched()

    assertFalse(start.pageOpen)
    assertEquals(listOf("A", "Browse", "B"), titles())
    assertEquals("Browse", tabs.activeTab.title)
  }

  @Test
  fun aLaunchOnBrowseFromAPostKeptFromBrowseShowsTheBrowseGridWhereItIs() {
    privacy.setStartOn(StartOn.Browse)
    tabs.activate(tabs.tabs.value.first { it.title == "Browse" }.id)
    tabs.openInBlock(listOf(Route.Post("p1", "m1", emptyList())))
    val kept = tabs.tabs.value.first { it.top is Route.Post }
    tabs.activate(kept.id)

    start.launched()

    assertEquals(listOf("Browse", kept.title, "A"), titles())
    assertEquals("Browse", tabs.activeTab.title)
  }

  @Test
  fun startsOnBrowseFromDifferentItemsKeepOneBrowseGrid() {
    privacy.setStartOn(StartOn.Browse)
    tabs.open(Route.Grid(listOf("b")), background = true)
    tabs.activate(tabs.tabs.value.first { it.title == "A" }.id)
    tabs.openInBlock(listOf(Route.Post("p1", "m1", emptyList())))
    val kept = tabs.tabs.value.first { it.top is Route.Post }

    listOf("A", "B", kept.title).forEachIndexed { i, item ->
      tabs.activate(tabs.tabs.value.first { it.title == item }.id)
      assertEquals(item, tabs.activeTab.title)
      if (i == 0) {
        start.launched()
      } else {
        start.left()
        time += 5.minutes + 1.seconds
        start.returned()
      }

      assertEquals(1, titles().count { it == "Browse" })
      assertEquals("Browse", tabs.activeTab.title)
    }
  }

  @Test
  fun aRecreatedActivityIsNotAStart() {
    start.launched()
    start.closePage()

    start.launched()

    assertFalse(start.pageOpen)
  }

  @Test
  fun comingBackAfterMoreThanFiveMinutesIsAStartButDoesNotBlurAgain() {
    start.launched()
    start.interact()
    start.closePage()

    start.left()
    time += 5.minutes + 1.seconds
    start.returned()

    assertTrue(start.pageOpen)
    assertTrue(start.interacted)
  }

  @Test
  fun aLaunchIsNotAUse() {
    start.launched()
    start.shown(tabs.activeTab.id)

    assertFalse(start.interacted)
  }

  @Test
  fun aLaunchOnBrowseIsNotAUseEitherAndNorIsAReturnToBrowse() {
    privacy.setStartOn(StartOn.Browse)
    start.launched()
    start.shown(tabs.activeTab.id)

    start.left()
    time += 5.minutes + 1.seconds
    start.returned()
    start.shown(tabs.activeTab.id)

    assertFalse(start.interacted)
  }

  @Test
  fun anotherItemShownIsAUse() {
    start.launched()
    start.closePage()
    tabs.previous()
    start.shown(tabs.activeTab.id)

    assertTrue(start.interacted)
  }

  @Test
  fun aBlurWaitingAtLaunchStillWaitsAfterAReturn() {
    start.launched()

    start.left()
    time += 5.minutes + 1.seconds
    start.returned()

    assertFalse(start.interacted)
  }

  private fun launchedOn(controller: TabsController) = queueStart(controller, privacy, time).apply { launched() }

  private fun route(route: Route) = Json.encodeToString(Route.serializer(), route)

  private fun v1(vararg routes: List<Route>): TabsController {
    val tabs = routes.mapIndexed { i, r -> """{"id":"t$i","routes":[${r.joinToString(",", transform = ::route)}]}""" }
    val file = InMemoryTextFile("""{"activeIndex":0,"tabs":[${tabs.joinToString(",")}]}""")
    return TabsController(FileTabStateStore(file))
  }

  @Test
  fun aFreshInstallOpensOnBrowse() {
    val fresh = TabsController()
    val start = launchedOn(fresh)

    assertFalse(start.pageOpen)
    assertEquals(listOf("Browse"), fresh.tabs.value.map { it.title })
    assertEquals(Route.Grid(emptyList()), fresh.activeTab.top)
  }

  @Test
  fun aMigratedV1FileWithOnlyTheBrowseGridOpensOnIt() {
    assertFalse(launchedOn(v1(listOf(Route.Grid(emptyList())))).pageOpen)
    assertFalse(launchedOn(v1(listOf(Route.Grid(emptyList())), listOf(Route.Grid(listOf("feed:following"))))).pageOpen)
    assertFalse(launchedOn(v1(listOf(Route.Grid(emptyList()), Route.Grid(listOf("a"))))).pageOpen)
  }

  @Test
  fun aMigratedV1FileWithAKeptPostOrTwoSourcesOpensTheQueuePage() {
    val post = Route.Post("p1", "m1", listOf("a"))
    assertTrue(launchedOn(v1(listOf(Route.Grid(listOf("a"))), listOf(post))).pageOpen)
    assertTrue(launchedOn(v1(listOf(Route.Grid(listOf("a")), post))).pageOpen)
    assertTrue(launchedOn(v1(listOf(Route.Grid(emptyList())), listOf(Route.Grid(listOf("a"))))).pageOpen)
  }

  @Test
  fun oneKeptPostOpensTheQueuePage() {
    val queue = TabsController().apply { open(Route.Post("p1", "m1", emptyList()), background = true) }

    assertTrue(launchedOn(queue).pageOpen)
  }

  @Test
  fun aReturnWithOnlyTheGridLeftStaysOnIt() {
    start.launched()
    assertTrue(start.pageOpen)
    tabs.close(tabs.tabs.value.first { it.title == "A" }.id)

    start.left()
    time += 5.minutes + 1.seconds
    start.returned()

    assertFalse(start.pageOpen)
  }

  @Test
  fun comingBackWithinFiveMinutesIsNot() {
    start.launched()
    start.closePage()

    start.left()
    time += 5.minutes
    start.returned()

    assertFalse(start.pageOpen)
  }
}
