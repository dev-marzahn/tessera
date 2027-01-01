package dev.marzahn.sankaku.tabs

import androidx.compose.runtime.snapshots.Snapshot
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.api.Feed
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.queue.SeenStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class QueueIndexTest {
  @Test
  fun indexedLookupsReportConcreteQueuePlaces() {
    val tabs = TabsController()
    val browse = tabs.activeTab
    tabs.pinFeeds(listOf(Feed.Following))
    val following = tabs.tabs.value.single { it.feed == Feed.Following }
    val sourceA = tabs.openSource("artist_a")
    val a1 = tabs.keepInto(sourceA, "a1")
    val a2 = tabs.keepInto(sourceA, "a2")
    val sourceB = tabs.openSource("artist_b")
    val b1 = tabs.keepInto(sourceB, "b1")

    val initial = tabs.queueIndex()
    assertEquals(listOf("Browse", "Artist A", "a1", "a2", "Artist B", "b1", "Following"), initial.tabs.map { it.title })
    assertEquals(6, initial.countedItems)
    assertEquals(listOf(1, 2, 3, 4, 5, 6, 6), initial.tabs.indices.map(initial::countedPosition))
    assertNull(tabs.blockPlace(0))
    assertEquals(BlockPlace.Head("Artist A", 2, sourceA.shortTitle), tabs.blockPlace(1))
    assertEquals(
      BlockPlace.Kept("Artist A", 1, 2, QueueKind.KeptPost, KeptProgress(0, 2), short = sourceA.shortTitle),
      tabs.blockPlace(2),
    )
    assertEquals(
      BlockPlace.Kept("Artist A", 2, 2, QueueKind.KeptPost, KeptProgress(0, 2), short = sourceA.shortTitle),
      tabs.blockPlace(3),
    )
    assertEquals(BlockPlace.Head("Artist B", 1, sourceB.shortTitle), tabs.blockPlace(4))
    assertEquals(
      BlockPlace.Kept("Artist B", 1, 1, QueueKind.KeptPost, KeptProgress(0, 1), short = sourceB.shortTitle),
      tabs.blockPlace(5),
    )
    assertNull(tabs.blockPlace(6))
    assertEquals(2, tabs.keptPostsOf(sourceA))
    assertEquals(1, tabs.keptPostsOf(sourceB))
    assertEquals(0, tabs.keptPostsOf(browse))
    assertEquals(0, tabs.keptPostsOf(a1))
    assertSame(sourceA, tabs.sourceOf(a1))
    assertSame(sourceA, tabs.sourceOf(a2))
    assertSame(sourceB, tabs.sourceOf(b1))
    assertNull(tabs.sourceOf(sourceA))
    assertNull(tabs.sourceOf(browse))
    assertEquals(sourceA.id, initial.contiguousBlockOf(sourceA.id)?.head)
    assertEquals(sourceA.id, initial.contiguousBlockOf(a1.id)?.head)
    assertEquals(sourceB.id, initial.contiguousBlockOf(b1.id)?.head)
    assertEquals(following.id, initial.contiguousBlockOf(following.id)?.head)
    assertEquals(6, tabs.queuePositionOf(Route.Grid(listOf("feed:following"))))
    assertEquals(2, tabs.queuePositionOf(Route.Grid(listOf("artist_a"))))
    assertEquals(5, tabs.queuePositionOf(Route.Grid(listOf("artist_b"))))
  }

  @Test
  fun indexedLookupsUpdateAcrossMutations() {
    val tabs = TabsController()
    tabs.pinFeeds(listOf(Feed.Following))
    val sourceA = tabs.openSource("artist_a")
    val a1 = tabs.keepInto(sourceA, "a1")
    val a2 = tabs.keepInto(sourceA, "a2")
    val sourceB = tabs.openSource("artist_b")
    val b1 = tabs.keepInto(sourceB, "b1")

    a1.markLater()
    assertEquals(
      KeptProgress(1, 2),
      (tabs.blockPlace(tabs.queueIndex().indexOf(a2.id)) as BlockPlace.Kept).decisions,
    )

    tabs.keepAgain(a1.id)
    assertEquals(
      KeptProgress(0, 2),
      (tabs.blockPlace(tabs.queueIndex().indexOf(a2.id)) as BlockPlace.Kept).decisions,
    )

    tabs.close(sourceA.id)
    assertEquals(5, tabs.queueIndex().countedItems)
    assertNull(tabs.sourceOf(a1))
    val closedA1 = tabs.blockPlace(tabs.queueIndex().indexOf(a1.id)) as BlockPlace.Kept
    assertTrue(closedA1.closed)
    assertEquals("Artist A", closedA1.source)
    assertEquals(1, closedA1.position)
    assertEquals(2, closedA1.count)

    tabs.reopenClosed()
    assertEquals(6, tabs.queueIndex().countedItems)
    assertEquals("Artist A", tabs.sourceOf(a1)?.title)
    assertFalse((tabs.blockPlace(tabs.queueIndex().indexOf(a1.id)) as BlockPlace.Kept).closed)

    tabs.activate(sourceB.id)
    sourceB.replaceTop(Route.Grid(listOf("artist_c")))
    assertEquals(5, tabs.queuePositionOf(Route.Grid(listOf("artist_c"))))
    assertNull(tabs.queuePositionOf(Route.Grid(listOf("artist_b"))))

    tabs.close(b1.id)
    assertEquals(0, tabs.keptPostsOf(sourceB))
    assertNull(tabs.blockPlace(tabs.queueIndex().indexOf(sourceB.id)))
  }

  @Test
  fun unviewedKeptTrackingAdvancesPastViewedPrefixAndResetsOnKeepAgainOrClear() {
    var now = Instant.parse("2026-12-05T12:00:00Z")
    val clock = object : Clock {
      override fun now() = now
    }
    val seen = SeenStore(InMemoryTextFile(), clock = clock)
    val tabs = TabsController(clock = clock)
    val source = tabs.openSource("artist_a")
    val p1 = tabs.keepInto(source, "p1")
    val p2 = tabs.keepInto(source, "p2")
    tabs.keepInto(source, "p3")

    assertTrue(tabs.hasUnviewedKeptPost(seen))
    assertFalse(tabs.everyKeptPostViewed(seen))
    assertEquals(0, tabs.queueIndex().unviewed.firstIndex(seen))

    now += 10.seconds
    seen.record("p1", "mp1")
    assertTrue(tabs.hasUnviewedKeptPost(seen))
    assertEquals(1, tabs.queueIndex().unviewed.firstIndex(seen))

    p2.markLater()
    assertTrue(tabs.hasUnviewedKeptPost(seen))
    assertEquals(2, tabs.queueIndex().unviewed.firstIndex(seen))

    seen.record("p3", "mp3")
    assertFalse(tabs.hasUnviewedKeptPost(seen))
    assertTrue(tabs.everyKeptPostViewed(seen))
    assertEquals(3, tabs.queueIndex().unviewed.firstIndex(seen))
    assertEquals(0, tabs.keptPostsLeftToView(seen))

    now += 10.seconds
    tabs.keepAgain(p1.id)
    assertTrue(tabs.hasUnviewedKeptPost(seen))
    assertFalse(tabs.everyKeptPostViewed(seen))
    assertEquals(0, tabs.queueIndex().unviewed.firstIndex(seen))
    assertEquals(1, tabs.keptPostsLeftToView(seen))

    now += 10.seconds
    seen.record("p1", "mp1")
    assertFalse(tabs.hasUnviewedKeptPost(seen))

    seen.clear()
    assertTrue(tabs.hasUnviewedKeptPost(seen))
    assertEquals(0, tabs.queueIndex().unviewed.firstIndex(seen))
    assertEquals(2, tabs.keptPostsLeftToView(seen))
  }

  @Test
  fun unviewedKeptResetsWhenEvictionOrClearAndRecordKeepSeenSizeUnchanged() {
    var now = Instant.parse("2026-12-05T12:00:00Z")
    val clock = object : Clock {
      override fun now() = now
    }
    val seen = SeenStore(InMemoryTextFile(), clock = clock, limit = 2)
    val tabs = TabsController(clock = clock)
    val source = tabs.openSource("artist_a")
    tabs.keepInto(source, "p1")
    tabs.keepInto(source, "p2")
    tabs.keepInto(source, "p3")

    now += 10.seconds
    seen.record("p1", "mp1")
    seen.record("p2", "mp2")
    assertEquals(2, tabs.queueIndex().unviewed.firstIndex(seen))
    assertTrue(tabs.hasUnviewedKeptPost(seen))

    now += 10.seconds
    seen.record("p3", "mp3")
    assertEquals(2, seen.size)
    assertTrue(tabs.hasUnviewedKeptPost(seen))
    assertFalse(tabs.everyKeptPostViewed(seen))
    assertEquals(0, tabs.queueIndex().unviewed.firstIndex(seen))

    now += 10.seconds
    seen.clear()
    seen.record("p2", "mp2")
    seen.record("p3", "mp3")
    assertEquals(2, seen.size)
    assertTrue(tabs.hasUnviewedKeptPost(seen))
    assertFalse(tabs.everyKeptPostViewed(seen))
    assertEquals(0, tabs.queueIndex().unviewed.firstIndex(seen))
  }

  @Test
  fun unviewedKeptCarriesViewedPrefixAcrossUnrelatedStructureChanges() {
    var now = Instant.parse("2026-12-05T12:00:00Z")
    val clock = object : Clock {
      override fun now() = now
    }
    val seen = SeenStore(InMemoryTextFile(), clock = clock)
    val tabs = TabsController(clock = clock)
    val sourceA = tabs.openSource("artist_a")
    val p1 = tabs.keepInto(sourceA, "p1")
    val p2 = tabs.keepInto(sourceA, "p2")
    val sourceB = tabs.openSource("artist_b")
    val b1 = tabs.keepInto(sourceB, "b1")

    now += 10.seconds
    seen.record("p1", "mp1")
    seen.record("p2", "mp2")
    assertEquals(2, tabs.queueIndex().unviewed.firstIndex(seen))

    tabs.close(b1.id)
    assertEquals(2, tabs.queueIndex().unviewed.firstIndex(seen))
    assertTrue(tabs.everyKeptPostViewed(seen))

    now += 10.seconds
    tabs.keepAgain(p1.id)
    tabs.openSource("artist_c")
    assertEquals(0, tabs.queueIndex().unviewed.firstIndex(seen))
    assertTrue(tabs.hasUnviewedKeptPost(seen))
    assertEquals(p1.id, tabs.queueIndex().keptTabs[0].id)
    assertEquals(p2.id, tabs.queueIndex().keptTabs[1].id)
  }

  @Test
  fun readingInsideAnOlderSnapshotDoesNotPoisonTheCachedIndex() {
    val tabs = TabsController()
    val source = tabs.openSource("artist_a")
    val before = Snapshot.takeSnapshot()
    try {
      source.replaceTop(Route.Grid(listOf("artist_b")))
      before.enter {
        assertEquals(2, tabs.queuePositionOf(Route.Grid(listOf("artist_a"))))
      }
      assertEquals(2, tabs.queuePositionOf(Route.Grid(listOf("artist_b"))))
      assertNull(tabs.queuePositionOf(Route.Grid(listOf("artist_a"))))
    } finally {
      before.dispose()
    }
  }
}
