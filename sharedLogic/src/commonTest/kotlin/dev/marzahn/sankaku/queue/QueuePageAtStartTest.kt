package dev.marzahn.sankaku.queue

import dev.marzahn.sankaku.queue.QueueKind.Feed
import dev.marzahn.sankaku.queue.QueueKind.KeptBook
import dev.marzahn.sankaku.queue.QueueKind.KeptPost
import dev.marzahn.sankaku.queue.QueueKind.Other
import dev.marzahn.sankaku.queue.QueueKind.Source
import io.kotest.property.Arb
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.enum
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.map
import io.kotest.property.arbitrary.withEdgecases
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class QueuePageAtStartTest {
  private val background = Arb.element(Feed, Other)

  @Test
  fun atMostOneSourceWithFeedsOrOtherScreensStaysOnItsGrid() = runTest {
    val withNoSource = Arb.list(background, 0..4)
    val withOneSource = Arb.list(background, 0..4).map { extras -> listOf(Source) + extras }
    val edgeCases = listOf(
      emptyList(),
      listOf(Source),
      listOf(Source, Feed),
      listOf(Source, Feed, Feed),
      listOf(Source, Other),
      listOf(Feed),
    )
    checkAll(withNoSource.withEdgecases(edgeCases)) { kinds ->
      assertFalse(QueuePageAtStart.opens(kinds), kinds.toString())
    }
    checkAll(withOneSource) { kinds ->
      assertFalse(QueuePageAtStart.opens(kinds), kinds.toString())
    }
  }

  @Test
  fun twoOrMoreSourcesOpenTheQueuePage() = runTest {
    val twoPlusSources = Arb.list(Arb.element(Source, Feed, Other), 0..4).map { extras ->
      listOf(Source, Source) + extras
    }.withEdgecases(
      listOf(Source, Source),
      listOf(Source, Source, Feed),
    )
    checkAll(twoPlusSources) { kinds ->
      assertTrue(QueuePageAtStart.opens(kinds), kinds.toString())
    }
  }

  @Test
  fun anyKeptItemOpensTheQueuePage() = runTest {
    val kept = Arb.element(KeptPost, KeptBook)
    val withKept = Arb.list(Arb.enum<QueueKind>(), 0..4)
    val edgeCases = listOf(
      listOf(Source, KeptPost),
      listOf(KeptPost),
      listOf(KeptPost, Feed),
      listOf(KeptBook),
    )
    for (case in edgeCases) {
      assertTrue(QueuePageAtStart.opens(case), case.toString())
    }
    checkAll(kept, withKept) { item, rest ->
      assertTrue(QueuePageAtStart.opens(rest + item), (rest + item).toString())
    }
  }
}
