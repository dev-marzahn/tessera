package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Tag

private class AskedUser(at: String, vararg blocks: Pair<String, List<String>>) {
  val phone = PhoneUser(at, *blocks)
  val offer = BlockOffer()
  var isQuiet = false

  val asked: String? get() = offer.title

  suspend fun does(move: PhoneUser.() -> Unit): String? {
    phone.move()
    offer.shown?.let(offer::end)
    offer.withdrawUnshown()
    offer.askAfterMove(phone.tabs, isQuiet)
    return asked
  }

  suspend fun swipesOnTo(item: String): String? = does { swipesOnThrough(item) }

  suspend fun swipesBackTo(item: String): String? = does { swipesBackThrough(item) }
}

private class WalkThread(private val meanwhile: () -> Unit = {}) : CoroutineDispatcher() {
  var walks = 0
    private set

  override fun dispatch(context: CoroutineContext, block: Runnable) {
    walks++
    meanwhile()
    block.run()
  }
}

@Tag("queue")
class DoneWithSourceTest {
  private suspend fun user(at: String, vararg blocks: Pair<String, List<String>> = queue) =
    AskedUser(at, *blocks).apply { does {} }

  private val queue = arrayOf("S" to listOf("s1", "s2"), "T" to listOf("t1", "t2"), "V" to emptyList())

  @Test
  fun openingATagAPostOrABookAsksNothingWhileTheSwipesReturn() = runTest {
    val opens = listOf<PhoneUser.() -> Unit>(
      { opens("A") },
      { opensAlone("t1") },
      { tabs.openLone(Route.Book("book")) },
    )
    for (item in listOf("s2", "S")) {
      for (open in opens) assertNull(user(at = item).does(open), "from $item")
    }
  }

  @Test
  fun aSourceWithItemsTheQueueOrTheRunHasYetToReachIsNotAskedAbout() = runTest {
    val inTheQueue = user(at = "s1")
    inTheQueue.does { opens("A") }
    inTheQueue.phone.keeps("a1")
    inTheQueue.phone.closes("s1")
    assertNull(inTheQueue.swipesOnTo("a1"))

    val inARun = user(at = "s1")
    inARun.does { startsRun(KeptRunKind.Kept, listOf("s1", "t1", "s2"), at = "s1") }
    assertNull(inARun.swipesOnTo("t1"))
  }

  @Test
  fun aSwipeBackOutOfASourceAsksNothing() = runTest {
    val user = user(at = "t1")
    assertNull(user.swipesBackTo("T"))
    assertNull(user.swipesBackTo("s2"))
  }

  @Test
  fun theSwipeThatLeavesAfterTheReturnAsksOnce() = runTest {
    val user = user(at = "s2")
    user.does { opens("A") }
    user.phone.keeps("a1")
    assertNull(user.swipesOnTo("a1"))
    assertEquals("A", user.swipesOnTo("s2"))
    assertEquals("S", user.swipesOnTo("T"))

    user.does { chooses("s2") }
    assertNull(user.swipesOnTo("A"))
  }

  @Test
  fun aSourceWhosePostToReturnToIsClosedIsAskedAboutOnTheNextMove() = runTest {
    val user = user(at = "s2")
    user.does { opens("A") }
    user.phone.keeps("a1", "a2")
    assertNull(user.swipesOnTo("a1"))
    user.phone.closes("s2")
    assertEquals("S", user.swipesOnTo("a2"))
  }

  @Test
  fun ofTwoSourcesDoneOnTheSameMoveTheOneLeftLastIsAskedAbout() = runTest {
    val user = user(at = "s2")
    user.does { opens("A") }
    user.phone.keeps("a1")
    user.swipesOnTo("a1")
    user.does { opens("B") }
    user.phone.keeps("b1", "b2")
    user.swipesOnTo("b1")
    user.phone.closes("s2")
    user.phone.closes("a1")
    assertEquals("A", user.swipesOnTo("b2"))
    assertEquals("B", user.swipesOnTo("T"))
    assertNull(user.swipesOnTo("t1"))
  }

  @Test
  fun leavingBySwipeOrByDroppingTheLastKeptPostAsksAtOnceWhateverLiesBehind() = runTest {
    val swiping = user(at = "s2")
    swiping.phone.item("s1").markLater()
    assertEquals("S", swiping.swipesOnTo("T"))

    val dropping = user(at = "s2")
    dropping.phone.closes("s1")
    assertEquals("S", dropping.does { closes("s2") })
  }

  @Test
  fun aFeedAClosedSourceAndASourceWithNothingKeptAreNotAskedAbout() = runTest {
    val feed = "feed:following"
    assertNull(user("f1", feed to listOf("f1"), "T" to listOf("t1")).swipesOnTo("T"))

    val closed = user(at = "s2")
    closed.phone.closes("S")
    assertNull(closed.swipesOnTo("T"))

    assertNull(user("S", "S" to emptyList(), "T" to listOf("t1")).swipesOnTo("T"))
  }

  @Test
  fun aMoveWhileTheQueuePageOrSortIsOpenAsksNothing() = runTest {
    val user = user(at = "s2")
    user.isQuiet = true
    assertNull(user.swipesOnTo("T"))
    user.isQuiet = false
    assertNull(user.swipesOnTo("t1"))
  }

  @Test
  fun clearViewedTakingTheItemShownAsksNothing() = runTest {
    val user = user(at = "s2")
    user.phone.item("s2").markLater()
    assertNull(user.does { clearsViewed() })
    assertEquals("T", user.phone.shown)
    assertNull(user.swipesOnTo("t1"))
  }

  @Test
  fun aSourceClosedDuringTheWalkOfThePathIsNotAskedAbout() = runTest {
    val phone = PhoneUser("s2", *queue)
    val walkThread = WalkThread { phone.closes("S") }
    assertNull(phone.doneOnSwipeTo("T", walkThread))
    assertEquals(1, walkThread.walks)
  }

  @Test
  fun aMoveWithNoSourceLeftToAskAboutWalksNoPath() = runTest {
    val walkThread = WalkThread()
    assertNull(PhoneUser("s1", *queue).doneOnSwipeTo("s2", walkThread))
    assertEquals(0, walkThread.walks)
  }

  private suspend fun PhoneUser.doneOnSwipeTo(item: String, walkThread: WalkThread): LeavingBlock.Done? {
    val sourcesLeft = SourcesLeft(walkThread)
    fun blockLeft() = sourcesLeft.blockLeftFor(tabs.queueIndex().contiguousBlockOf(tabs.active.value))
    blockLeft()
    swipesOnThrough(item)
    return sourcesLeft.doneOnLeaving(blockLeft(), tabs, offered = emptySet())
  }

  @Test
  fun anOfferMadeUnderACardWaitsUntilTheCardGoes() = runTest {
    for (card in listOf(UpNextCard.End, UpNextCard.KeptEnd)) {
      val user = user(at = "s2")
      user.offer.waitUnder(card, isFindLineDue = false, shownBlock = null)
      assertNull(user.swipesOnTo("T"), "under $card")
      assertEquals(emptySet(), user.offer.offered)

      user.offer.waitUnder(card = null, isFindLineDue = false, shownBlock = null)
      assertEquals("S", user.asked)
    }
  }

  @Test
  fun anOfferAlreadyShownOutlastsAnEndCard() = runTest {
    val user = user(at = "s2")
    user.swipesOnTo("T")
    user.offer.waitUnder(UpNextCard.End, isFindLineDue = false, shownBlock = null)
    user.offer.waitUnder(card = null, isFindLineDue = false, shownBlock = null)
    assertEquals("S", user.asked)
  }

  @Test
  fun anOfferStillWaitingForALineIsDroppedOnceItsSourceIsAheadAgain() = runTest {
    val user = user("s1", "R" to emptyList(), "S" to listOf("s1"), "T" to listOf("t1"))
    user.offer.holdBack(hold = true, shownBlock = null)
    user.swipesOnTo("T")
    assertEquals(user.phone.item("S").id, user.offer.shownOrWaiting)

    user.does { chooses("R") }
    user.offer.holdBack(hold = false, shownBlock = null)
    assertNull(user.asked)
    user.phone.swipesOnThrough("S", "s1")
    user.does {}
    assertEquals("S", user.swipesOnTo("T"))
  }
}
