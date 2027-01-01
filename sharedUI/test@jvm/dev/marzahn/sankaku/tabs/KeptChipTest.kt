package dev.marzahn.sankaku.tabs

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.queue.SeenStore
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("queue")
class KeptChipTest {
  private var now = Instant.parse("2026-11-14T12:00:00Z")
  private val clock = object : Clock {
    override fun now() = now
  }
  private val tabs = TabsController(clock = clock)
  private val privacy = PrivacySettings(InMemoryTextFile())
  private val seen = SeenStore(InMemoryTextFile(), clock)

  private fun source(tag: String): TabState {
    val route = Route.Grid(listOf(tag))
    tabs.open(route, background = true)
    return tabs.tabs.value.last { it.top == route }
  }

  private fun keepInto(into: TabState, id: String) {
    tabs.activate(into.id)
    tabs.openInBlock(listOf(Route.Post(id, md5 = "m$id", originTags = emptyList(), label = "Post $id", rating = "s")))
  }

  private fun keptRows() =
    queueRows(tabs.tabs.value, emptyList(), null, null, gOnly = false, QueueFilter.Kept, emptySet()) { null }

  private fun heads(rows: List<QueueRow>) = rows.mapNotNull {
    when (it) {
      is QueueRow.ClosedBlock -> it.title
      is QueueRow.Item -> it.tab.title.takeUnless { _ -> it.indented }
      else -> null
    }
  }

  @Test
  fun keptListsTheBlocksWithAKeptPostTheOneLastKeptIntoFirst() {
    val older = source("artist_a")
    val newer = source("artist_b")
    source("artist_none")
    keepInto(older, "p1")
    now += 1.hours
    keepInto(newer, "p2")
    now += 1.hours
    keepInto(older, "p3")

    val rows = keptRows()

    assertEquals(listOf("Artist A", "Artist B"), heads(rows))
    val first = rows.first() as QueueRow.Item
    assertEquals(now, first.lastKept)
    assertEquals(2, first.fold?.kept)
  }

  @Test
  fun aClosedSourcesKeptPostsAreListedToo() {
    val closing = source("artist_c")
    val open = source("artist_d")
    keepInto(closing, "p1")
    now += 1.hours
    keepInto(open, "p2")
    tabs.close(closing.id)

    val rows = keptRows()

    assertEquals(listOf("Artist D", "from Artist C (closed)"), heads(rows))
    assertEquals(now - 1.hours, (rows[1] as QueueRow.ClosedBlock).lastKept)
  }

  @Test
  fun theOtherChipsCarryNoKeptTime() {
    val a = source("artist_a")
    keepInto(a, "p1")
    val rows = queueRows(tabs.tabs.value, emptyList(), null, null, gOnly = false, QueueFilter.All, emptySet()) { null }
    assertNull(rows.filterIsInstance<QueueRow.Item>().firstNotNullOfOrNull { it.lastKept })
  }

  @Test
  fun keptWordsSayTheTimeTodayAndTheDayBefore() {
    val zone = TimeZone.UTC
    assertEquals("kept 09:05", keptWords(Instant.parse("2026-11-14T09:05:00Z"), now, zone))
    assertEquals("kept yesterday", keptWords(Instant.parse("2026-11-13T23:00:00Z"), now, zone))
    assertEquals("kept Tuesday", keptWords(Instant.parse("2026-11-10T10:00:00Z"), now, zone))
    assertEquals("kept 2 Nov", keptWords(Instant.parse("2026-11-02T10:00:00Z"), now, zone))
    assertNull(keptWords(Instant.fromEpochSeconds(0), now, zone))
  }

  @Test
  @Tag("heavy")
  fun theChipShowsItsBlocksAndStaysUntilAStart() = runComposeUiTest {
    val a = source("artist_a")
    source("artist_none")
    keepInto(a, "p1")
    now += 5.minutes
    val start = queueStart(tabs, privacy)
    setContent {
      SankakuTheme {
        PhoneQueuePage(
          onDismiss = {}, controller = tabs, posts = TabPosts.None, privacy = privacy, seen = seen,
          interacted = { true }, onInteract = {},
          folding = true, chipMemory = start,
        )
      }
    }
    waitForIdle()

    onNodeWithText("Kept · 1").performClick()
    waitForIdle()
    onNodeWithText("Artist A", useUnmergedTree = true).assertExists()
    onNodeWithText("Artist None", useUnmergedTree = true).assertDoesNotExist()
    onNodeWithText("· kept ", substring = true, useUnmergedTree = true).assertExists()
    assertEquals(QueueFilter.Kept, start.chip)

    runOnIdle { start.launched() }
    waitForIdle()
    assertEquals(QueueFilter.All, start.chip)
    onNodeWithText("Artist None", useUnmergedTree = true).assertExists()
  }

  private fun tab(id: String) = tabs.tabs.value.first { (it.top as? Route.Post)?.id == id }

  private fun oneUnseenOneSeenOneLater(): TabState {
    val a = source("artist_a")
    val b = source("artist_b")
    source("artist_none")
    keepInto(a, "p1")
    keepInto(a, "p2")
    keepInto(a, "p3")
    keepInto(b, "p4")
    now += 5.minutes
    seen.record("p1", "mp1")
    seen.record("p4", "mp4")
    tab("p2").markLater()
    tabs.activate(a.id)
    return a
  }

  private fun ComposeUiTest.showPage() {
    setContent {
      SankakuTheme {
        PhoneQueuePage(
          onDismiss = {}, controller = tabs, posts = TabPosts.None, privacy = privacy, seen = seen,
          interacted = { true }, onInteract = {}, folding = true,
        )
      }
    }
    waitForIdle()
  }

  @Test
  @Tag("heavy")
  fun theChipsAreAllKeptUnseenAndLaterWithTheirCountsAndNoNewOrStarted() = runComposeUiTest {
    oneUnseenOneSeenOneLater()
    showPage()

    assertEquals(listOf("All", "Kept · 4", "Unseen · 1", "Later · 1"), chipLabels())
  }

  private fun ComposeUiTest.chipLabels() =
    onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
      .fetchSemanticsNodes()
      .map { it.config[SemanticsProperties.Text].joinToString() }

  private fun unseenRows(gOnly: Boolean = false) =
    queueRows(
      tabs.tabs.value, emptyList(), null, null, gOnly, QueueFilter.Unseen, null, seen = { it.seenSinceKept(seen) },
    ) { null }
      .filterIsInstance<QueueRow.Item>()
      .map { it.tab.title }

  @Test
  @Tag("heavy")
  fun withGOnlyAnUnseenKeptPostItHidesIsNeitherCountedNorListed() = runComposeUiTest {
    privacy.setGOnly(true)
    val a = source("artist_a")
    keepRated(a, "p1", "e")
    keepRated(a, "p2", "s")
    showPage()

    assertEquals(listOf("All", "Kept · 1", "Unseen · 1"), chipLabels())
    assertEquals(listOf("Artist A", "Post p2"), unseenRows(gOnly = true))
  }

  @Test
  @Tag("heavy")
  fun aKeptPostMovedOrDetachedFromItsBlockIsNeitherCountedNorListedUnderUnseen() = runComposeUiTest {
    val a = source("artist_a")
    keepInto(a, "p1")
    keepInto(a, "p2")
    keepInto(a, "p3")
    tab("p3").block = null
    tabs.move(tabs.tabs.value.indexOf(tab("p2")), 0)
    showPage()

    assertEquals(listOf("All", "Kept · 1", "Unseen · 1"), chipLabels())
    assertEquals(listOf("Artist A", "Post p1"), unseenRows())
  }

  @Test
  @Tag("heavy")
  fun unseenAndLaterShowOnlyWhileTheyCountAPost() = runComposeUiTest {
    val a = source("artist_a")
    keepInto(a, "p1")
    now += 5.minutes
    seen.record("p1", "mp1")
    showPage()

    onNodeWithText("Kept · 1").assertExists()
    onNodeWithText("Unseen", substring = true).assertDoesNotExist()
    onNodeWithText("Later", substring = true).assertDoesNotExist()
  }

  @Test
  fun unseenListsTheBlocksWithAKeptPostNotSeenNorLaterEachWithOnlyThosePosts() {
    oneUnseenOneSeenOneLater()

    assertEquals(listOf("Artist A", "Post p3"), unseenRows())
  }

  @Test
  @Tag("heavy")
  fun anUnseenRowStartsAnUnseenRunAtThatPost() = runComposeUiTest {
    showUnseenAcrossTwoBlocks()
    onNodeWithContentDescription("2 not seen").performSemanticsAction(SemanticsActions.Expand)
    waitForIdle()
    onNodeWithText("Post p3").performClick()
    waitForIdle()

    assertEquals(tab("p3").id, tabs.activeTab.id)
    assertEquals(KeptRunKind.Unseen, tabs.keptRunKind())
    assertEquals(3, tabs.runProgress()?.decisions?.total)
    assertUnseenRunEndsAfter("p3", "p4")
  }

  @Test
  @Tag("heavy")
  fun goingThroughUnseenVisitsOnlyTheUnseenPostsInTheChipsOrderThenEnds() = runComposeUiTest {
    showUnseenAcrossTwoBlocks()
    onNodeWithText("Go through unseen · 3").performClick()
    waitForIdle()

    assertUnseenRunEndsAfter("p0", "p3", "p4")
  }

  private fun ComposeUiTest.showUnseenAcrossTwoBlocks() {
    val a = source("artist_a")
    val b = source("artist_b")
    keepInto(a, "p0")
    keepInto(a, "p1")
    keepInto(a, "p2")
    keepInto(a, "p3")
    keepInto(b, "p4")
    keepInto(b, "p5")
    now += 5.minutes
    seen.record("p1", "mp1")
    seen.record("p5", "mp5")
    tab("p2").markLater()
    tabs.activate(a.id)
    showPage()

    onNodeWithText("Unseen · 3").performClick()
    waitForIdle()
  }

  private fun assertUnseenRunEndsAfter(vararg posts: String) {
    val upNext = noUpNext(tabs)
    for (post in posts) {
      assertNull(upNext.card)
      assertEquals(post, (tabs.activeTab.top as Route.Post).id)
      upNext.forward()
    }
    assertEquals(UpNextCard.KeptEnd, upNext.card)
    assertEquals(KeptRunKind.Unseen, tabs.keptTally()?.kind)
  }

  private fun keepRated(into: TabState, id: String, rating: String) {
    tabs.activate(into.id)
    tabs.openInBlock(
      listOf(Route.Post(id, md5 = "m$id", originTags = emptyList(), label = "Post $id", rating = rating)),
    )
  }

  @Test
  fun withGOnlyABlockWhoseKeptPostsItHidesIsntListed() {
    val hidden = source("artist_h")
    val shown = source("artist_s")
    keepRated(hidden, "p1", "e")
    now += 1.hours
    keepRated(shown, "p2", "s")
    now += 1.hours
    keepRated(shown, "p3", "e")

    val rows = queueRows(tabs.tabs.value, emptyList(), null, null, gOnly = true, QueueFilter.Kept, emptySet()) { null }

    assertEquals(listOf("Artist S"), heads(rows))
    assertEquals(now - 1.hours, (rows.first() as QueueRow.Item).lastKept)
  }

  @Test
  fun aKeptPostFoundWithoutItsHeadIsTimedAsItsBlock() {
    val older = source("artist_a")
    val newer = source("artist_b")
    keepInto(older, "p1")
    now += 1.hours
    keepInto(newer, "p2")

    val rows = queueRows(tabs.tabs.value, emptyList(), null, "Post", gOnly = false, QueueFilter.Kept, null) { null }
    val items = rows.filterIsInstance<QueueRow.Item>()

    assertEquals(listOf("Post p2", "Post p1"), items.map { it.tab.title })
    assertEquals(now, items.first().lastKept)
  }
}
