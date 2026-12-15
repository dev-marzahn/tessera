package dev.marzahn.sankaku.queue

import dev.marzahn.sankaku.api.Feed
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SourceKeyTest {
  @Test
  fun contentTagsAreNormalisedAndSorted() {
    assertEquals(SourceKey.of(listOf("b_tag", "a_tag")), SourceKey.of(listOf(" A_Tag ", "b_tag", "a_tag", "")))
  }

  @Test
  fun aSearchOfEverythingHasNoKey() {
    assertNull(SourceKey.of(emptyList()))
    assertNull(SourceKey.of(listOf("order:popularity")))
    assertNull(SourceKey.of(listOf("order:quality", "rating:s")))
  }

  @Test
  fun aFeedIsExactlyAFeedTokenWithAtMostARating() {
    assertEquals(Feed.Following, QueueKind.feedOf(listOf("feed:following")))
    assertEquals(Feed.ForYou, QueueKind.feedOf(listOf("rating:s", "feed:for-you")))
    assertEquals(QueueKind.Feed, QueueKind.ofGrid(listOf("feed:following")))
  }

  @Test
  fun aFeedWithATagOrAnOrderIsASource() {
    assertNull(QueueKind.feedOf(listOf("feed:following", "artist_x")))
    assertNull(QueueKind.feedOf(listOf("feed:following", "order:popularity")))
    assertNull(QueueKind.feedOf(listOf("feed:following", "feed:for-you")))
    assertEquals(QueueKind.Source, QueueKind.ofGrid(listOf("feed:following", "artist_x")))
    assertEquals(QueueKind.Source, QueueKind.ofGrid(listOf("artist_x")))
    assertEquals(QueueKind.Source, QueueKind.ofGrid(emptyList()))
  }
}
