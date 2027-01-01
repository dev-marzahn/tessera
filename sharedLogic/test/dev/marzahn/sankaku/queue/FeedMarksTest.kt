package dev.marzahn.sankaku.queue

import dev.marzahn.sankaku.api.Feed
import dev.marzahn.sankaku.data.PageCursor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class FeedMarksTest {
  private val now = Instant.parse("2026-11-12T12:00:00Z")

  private fun feed(newer: Int, old: Int): List<FeedPost> =
    (List(newer) { "n$it" } + List(old) { "p$it" }).mapIndexed { i, id ->
      FeedPost(id, TOP_TIME - i * 60L, PageCursor(if (i < 40) null else "c${i / 40}", i / 40 + 1))
    }

  private fun mark(posts: List<FeedPost>, id: String) = posts.first { it.id == id }.mark

  private fun marks(top: FeedMark, gap: FeedGap? = null, at: Instant = now - 1.days) =
    FeedMarks(top, gap, at.epochSeconds)

  private fun FeedMarks?.plain() = this?.copy(reached = FeedReached())

  private fun headings(posts: List<FeedPost>, marks: FeedMarks?, atTop: Boolean = true, feed: Feed = Feed.Following) =
    FeedReading.headings(feed, posts, atTop, marks, now, CONTEXT)

  private fun late(posts: List<FeedPost>, atTop: Boolean, marks: FeedMarks?, context: String? = CONTEXT): Set<String> =
    FeedReading.late(Feed.Following, posts, atTop, marks, context)

  @Test
  fun nothingNewSaysCaughtUpAtTheTop() {
    val posts = feed(0, 60)
    assertEquals(
      listOf(PlacedHeading(0, FeedHeading.UpToDate(gapLeft = null))),
      headings(posts, marks(mark(posts, "p0"))),
    )
  }

  private fun visited(seen: List<FeedPost>, first: Int, last: Int, start: FeedMarks? = null): FeedMarks =
    visit(start).apply { reach(seen, atTop = true, first, last) }.marks!!

  private fun withLate(posts: List<FeedPost>, index: Int, id: String): List<FeedPost> {
    val time = (posts[index - 1].time + posts[index].time) / 2
    return posts.take(index) + FeedPost(id, time, posts[index].cursor) + posts.drop(index)
  }

  @Test
  fun aPostThatTurnsUpBelowTheTopIsNew() {
    val seen = feed(0, 60)
    val marks = visited(seen, 0, 20)
    val posts = withLate(seen, 5, "late")

    assertEquals(setOf("late"), late(posts, atTop = true, marks))
    assertEquals(
      listOf(PlacedHeading(0, FeedHeading.New(1, more = false, gapLeft = null, late = 1, firstLate = 5))),
      headings(posts, marks),
    )
  }

  @Test
  fun aVisitKeepsWhatItReachedUpToALimit() {
    val posts = feed(0, FeedReached.MAX_POSTS + 100)

    val marks = visited(posts, 0, posts.lastIndex)

    assertEquals(FeedReached.MAX_POSTS, marks.reached.posts.size)
    assertTrue("p0" in marks.reached.posts)
    assertTrue(!marks.reached.lateAt(posts.last().time, CONTEXT))
    assertTrue(marks.reached.lateAt(posts[10].time, CONTEXT))
  }

  @Test
  fun theContextIsTheSearchAndTheFollows() {
    val context = FeedReading.context(listOf("rating:s", "feed:following"), listOf("t2", "t1"))
    assertEquals(context, FeedReading.context(listOf("feed:following", "rating:s"), listOf("t1", "t2")))
    assertTrue(context != FeedReading.context(listOf("feed:following"), listOf("t1", "t2")))
    assertTrue(context != FeedReading.context(listOf("rating:s", "feed:following"), listOf("t1", "t2", "t3")))
  }

  @Test
  fun stretchesReadFarApartKeepTheirOwnReadTimes() {
    val posts = feed(0, 60)
    val old = FeedReached().with(posts.subList(0, 21), now.epochSeconds - 3 * 86_400L, CONTEXT)
    val both = old.with(posts.subList(10, 31), now.epochSeconds, CONTEXT)

    assertEquals(2, both.spans.size)
    assertEquals(setOf(now.epochSeconds - 3 * 86_400L, now.epochSeconds), both.spans.map { it.read }.toSet())
  }

  @Test
  fun aDroppedPostWithTheSameTimeAsAKeptOneIsntTakenForLate() {
    val posts = feed(0, FeedReached.MAX_POSTS + 10)
    val twin = posts[FeedReached.MAX_POSTS - 1]
    val marks = visited(posts + FeedPost("twin", twin.time), 0, posts.size)

    assertTrue(twin.id in marks.reached.posts)
    assertTrue("twin" !in marks.reached.posts)
    assertTrue(!marks.reached.lateAt(twin.time, CONTEXT))
  }

  @Test
  fun whileTheNewestPostReachedIsntLoadedTheCountIsAtLeastWhatIsLoaded() {
    val posts = feed(80, 60).take(80)
    val top = feed(80, 60).first { it.id == "p0" }.mark

    assertEquals(
      listOf(PlacedHeading(0, FeedHeading.New(80, more = true, gapLeft = null))),
      headings(posts, marks(top)),
    )
  }

  @Test
  fun aDeletedNewestPostReachedIsFoundByItsTime() {
    val all = feed(5, 60)
    val top = mark(all, "p0")
    val posts = all.filterNot { it.id == "p0" }

    assertEquals(PlacedHeading(5, FeedHeading.CaughtUp), headings(posts, marks(top)).last())
  }

  @Test
  fun aGapsLeftCountsTheLoadedPostsWhenItsEndIsLoaded() {
    val posts = feed(46, 60)
    val gap = FeedGap(stop = mark(posts, "n8"), until = mark(posts, "p0"), left = 99, since = now.epochSeconds)

    val shown = headings(posts, marks(mark(posts, "n5"), gap))

    assertTrue(PlacedHeading(9, FeedHeading.Continue(37, offer = false)) in shown)
  }

  @Test
  fun aGapWithNoPostsLeftShowsNoContinue() {
    val all = feed(5, 60)
    val gap = FeedGap(stop = mark(all, "p2"), until = mark(all, "p3"), left = 4, since = now.epochSeconds)
    val posts = all.filterNot { it.id == "p2" || it.id == "p3" }

    val shown = headings(posts, marks(mark(all, "p0"), gap))

    assertEquals(
      listOf(
        PlacedHeading(0, FeedHeading.New(5, more = false, gapLeft = null)),
        PlacedHeading(5, FeedHeading.CaughtUp),
      ),
      shown,
    )
  }

  @Test
  fun aGapOpenedMidwayShowsItsHeadingsButNoNNew() {
    val all = feed(46, 60)
    val posts = all.drop(40)
    val gap = FeedGap(stop = mark(all, "n41"), until = mark(all, "p0"), left = 4, since = now.epochSeconds)

    val shown = headings(posts, marks(mark(all, "n5"), gap), atTop = false)

    assertEquals(
      listOf(PlacedHeading(2, FeedHeading.Continue(4, offer = false)), PlacedHeading(6, FeedHeading.CaughtUp)),
      shown,
    )
  }

  @Test
  fun aFollowingGapNeverExpiresAndIsOfferedOnceAfterSevenDays() {
    val posts = feed(46, 60)
    val gap = FeedGap(
      stop = mark(posts, "n8"), until = mark(posts, "p0"), left = 37, since = (now - 7.days).epochSeconds,
    )

    val offered = headings(posts, marks(mark(posts, "n5"), gap, at = now - 30.days))
    val answered = headings(posts, marks(mark(posts, "n5"), gap.copy(offered = true), at = now - 30.days))
    val young = headings(posts, marks(mark(posts, "n5"), gap.copy(since = (now - 7.days + 1.hours).epochSeconds)))

    assertTrue(PlacedHeading(9, FeedHeading.Continue(37, offer = true)) in offered)
    assertTrue(PlacedHeading(9, FeedHeading.Continue(37, offer = false)) in answered)
    assertTrue(PlacedHeading(9, FeedHeading.Continue(37, offer = false)) in young)
  }

  private fun visit(start: FeedMarks?, feed: Feed = Feed.Following) = FeedVisit(feed, start, now, CONTEXT)

  @Test
  fun aFirstVisitMarksTheNewestPostReached() {
    val posts = feed(0, 60)
    val visit = visit(null)

    visit.reach(posts, atTop = true, first = 0, last = 11)
    visit.reach(posts, atTop = true, first = 20, last = 31)

    assertEquals(marks(mark(posts, "p0"), at = now), visit.marks.plain())
  }

  @Test
  fun scrollingBackUpOrRefreshingNeverMovesAMark() {
    val posts = feed(41, 60)
    val visit = visit(marks(mark(posts, "p0")))
    visit.reach(posts, atTop = true, first = 0, last = 9)
    visit.reach(posts, atTop = true, first = 10, last = 20)
    val before = visit.marks.plain()

    visit.reach(posts, atTop = true, first = 2, last = 12)
    visit.reach(posts, atTop = true, first = 0, last = 0)

    assertEquals(before, visit.marks.plain())
    assertEquals(mark(posts, "n20"), visit.marks!!.gap!!.stop)
    assertEquals(20, visit.marks!!.gap!!.left)
  }

  @Test
  fun aSecondGapMergesWithTheFirst() {
    val posts = feed(46, 60)
    val first = FeedGap(
      stop = mark(posts, "n8"), until = mark(posts, "p0"), left = 37, since = (now - 2.days).epochSeconds,
    )
    val visit = visit(marks(mark(posts, "n5"), first))

    visit.reach(posts, atTop = true, first = 0, last = 1)

    val merged = FeedGap(
      stop = mark(posts, "n1"), until = mark(posts, "p0"), left = 3 + 37, since = first.since, read = 4,
      readEnd = mark(posts, "n8"),
    )
    assertEquals(marks(mark(posts, "n0"), merged, at = now), visit.marks.plain())
  }

  @Test
  fun aMergedGapCountsOnlyItsUnreadPostsOnceBothEndsAreLoaded() {
    val posts = feed(46, 60)
    val first = FeedGap(
      stop = mark(posts, "n8"), until = mark(posts, "p0"), left = 37, since = (now - 2.days).epochSeconds,
    )
    val visit = visit(marks(mark(posts, "n5"), first))
    visit.reach(posts, atTop = true, first = 0, last = 1)

    val shown = headings(posts, visit.marks)

    assertTrue(PlacedHeading(2, FeedHeading.Continue(40, offer = false)) in shown, "$shown")
  }

  @Test
  fun forYouOpenedMidwayStillKeepsWhenItWasRead() {
    val posts = feed(0, 60)
    val visit = visit(null, Feed.ForYou)

    visit.reach(posts.drop(20), atTop = false, first = 0, last = 3)

    assertEquals(now.epochSeconds, visit.marks?.at)
  }

  @Test
  fun readingIntoTheGapMovesTheStopMarkAndReachingItsEndClosesIt() {
    val posts = feed(46, 60)
    val gap = FeedGap(stop = mark(posts, "n8"), until = mark(posts, "p0"), left = 37, since = now.epochSeconds)
    val start = marks(mark(posts, "n5"), gap)

    val partly = visit(start).apply { reach(posts.drop(40), atTop = false, first = 0, last = 1) }
    val through = visit(start).apply { reach(posts, atTop = true, first = 0, last = 50) }

    assertEquals(gap.copy(stop = mark(posts, "n41"), left = 4), partly.marks!!.gap)
    assertEquals(marks(mark(posts, "n0"), at = now), through.marks.plain())
  }

  @Test
  fun anAnsweredOfferIsntOfferedAgainAndLetGoDropsTheGap() {
    val posts = feed(46, 60)
    val gap = FeedGap(
      stop = mark(posts, "n8"), until = mark(posts, "p0"), left = 37, since = (now - 8.days).epochSeconds,
    )
    val start = marks(mark(posts, "n5"), gap)

    val shown = visit(start).apply { offerShown() }
    val kept = visit(start).apply { offerShown(); keep() }
    val letGo = visit(start).apply { letGo() }

    assertTrue(shown.marks!!.gap!!.offered)
    assertTrue(headings(posts, shown.shown).any { (it.heading as? FeedHeading.Continue)?.offer == true })
    assertTrue(kept.marks!!.gap!!.offered)
    assertTrue(headings(posts, kept.shown).none { (it.heading as? FeedHeading.Continue)?.offer == true })
    assertNull(letGo.marks!!.gap)
    assertTrue(headings(posts, letGo.shown).none { it.heading is FeedHeading.Continue })
  }

  private companion object {
    const val TOP_TIME = 1_794_481_200L

    val CONTEXT = FeedReading.context(listOf("feed:following", "rating:s"), listOf("t1", "t2"))
  }
}
