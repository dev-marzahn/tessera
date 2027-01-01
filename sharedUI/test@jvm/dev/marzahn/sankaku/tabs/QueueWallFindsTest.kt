package dev.marzahn.sankaku.tabs

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Tag

@Tag("queue")
class QueueWallFindsTest {
  private fun user(at: String = "U3") = PhoneUser(at, "S" to listOf("U1", "U2", "U3", "U4"), "T" to listOf("U5", "U6"))

  private fun PhoneUser.wallFinds() = WallFinds(checkNotNull(tabs.moves.pathNow), tabs.queueIndex())

  private fun PhoneUser.facts() =
    WallFacts(tabs.active.value, emptyMap(), seen, { null }, tabs.tagType, keptTime = { null })

  private fun PhoneUser.listed(filter: QueueFilter, query: String? = null): WallPosts {
    val listing = queueListing(
      tabs.tabs.value,
      emptyList(),
      inline = null,
      query = null,
      gOnly.value,
      filter,
      seen = seen,
      staysListed = wallFinds().staysListed,
    )
    return WallPosts(listing, filter, query, facts())
  }

  private fun PhoneUser.wall(filter: QueueFilter, query: String? = null): List<WallBlock> =
    queueWall(listed(filter, query), facts(), wallFinds())

  private fun PhoneUser.finds(filter: QueueFilter, query: String? = null): List<WallFind> =
    wall(filter, query).flatMap { it.tiles }.filterIsInstance<WallFind>()

  private fun PhoneUser.counts(filter: QueueFilter, query: String? = null): List<String> =
    wall(filter, query).map { block -> (listOf(block.divider.title) + block.divider.counts).joinToString(" · ") }

  private fun PhoneUser.lists(
    filter: QueueFilter = QueueFilter.All,
    query: String? = null,
  ): List<String> = wall(filter, query).map { block ->
    val name = block.divider.source?.let { nameOf(it.tab) } ?: "(${block.divider.title})"
    (listOf(name) + block.tiles.map { described(it) }).joinToString(" ")
  }

  private fun PhoneUser.described(item: WallItem): String {
    if (item !is WallFind) return nameOf(item.tab)
    return (if (item.place.onAFind) ">>" else ">") + "${item.place.number}:${nameOf(item.tab)}"
  }

  private fun PhoneUser.taps(name: String, filter: QueueFilter = QueueFilter.All, query: String? = null) {
    val find = finds(filter, query).single { nameOf(it.tab) == name }
    tabs.showFind(find, wall(filter, query), listed(filter, query).run)
  }

  private fun PhoneUser.findsTwoDeepLeftWithBack() {
    opens("A")
    keeps("a1", "a2")
    swipesOnThrough("a1")
    opens("B")
    keeps("b1", "b2")
    assertEquals(listOf("a1", "A", "U3"), List(3) { goesBack() })
  }

  @Test
  fun findsTwoDeepStandAfterTheirPostInTheOrderTheSwipesShowThem() {
    val user = user()
    user.findsTwoDeepLeftWithBack()

    assertTrue("S U1 U2 U3 >1:a1 >>2:b1 >>3:b2 >4:a2 U4" in user.lists(), user.lists().toString())
    assertEquals(
      listOf("S U1 U2 U3 >1:a1 >>2:b1 >>3:b2 >4:a2 U4", "T U5 U6"),
      user.lists(QueueFilter.Unseen),
    )
    user.swipesOnThrough("a1", "b1", "b2", "a1", "a2", "U3", "U4")
    assertTrue(user.lists().any { it.startsWith("A a1 a2") }, "done, they stand in their own block again")
  }

  private fun PhoneUser.spoken(name: String): String =
    finds(QueueFilter.All).single { nameOf(it.tab) == name }.spoken

  @Test
  fun afterASwipeOnOutOfASearchItsFindsStandAfterTheItemItWasOpenedFrom() {
    val user = user()
    user.opens("A")
    user.keeps("a1", "a2")
    user.opensForLater("D")
    assertTrue("A >1:a1 >2:a2 >3:D" in user.lists(), user.lists().toString())
    user.swipesOnThrough("a1")

    val lists = user.lists()
    assertTrue("S U1 U2 U3 >1:a2 >2:D U4" in lists && "A a1" in lists, lists.toString())
    assertEquals("a2, kept from A, next, 1 of 2, found on U3", user.spoken("a2"))
    assertEquals("D, search, next, 2 of 2, found on U3", user.spoken("D"))
    user.swipesOnThrough("a2", "D", "U3", "U4")
  }

  @Test
  fun afterAnotherPlaceIsChosenInsideASearchItsFindsStandAfterTheItemItWasOpenedFrom() {
    for (onAFind in listOf(false, true)) {
      val user = user()
      user.opens("A")
      user.keeps("a1", "a2")
      user.swipesOnThrough("a1")
      user.opens("B")
      if (onAFind) user.keeps("b0")
      user.keeps("b1")
      if (onAFind) user.swipesOnThrough("b0")
      user.chooses("U3")

      val lists = user.lists()
      assertTrue("S U1 U2 U3 >2:a2 U4" in lists && "A a1 >1:b1" in lists, lists.toString())
      assertEquals("b1, kept from B, next, 1 of 2, found on a1", user.spoken("b1"))
      user.swipesOnThrough("b1", "a1", "a2", "U3", "U4")
    }
  }

  @Test
  fun aSearchForLaterStaysWithTheFindsOfTheSearchLeftWhenTheItemThatOneWasOpenedFromIsNotListed() {
    val user = PhoneUser("x1", "S" to listOf("U1", "x1", "U2"))
    user.opens("A")
    user.keeps("a1", "a2")
    user.opensForLater("D")
    user.swipesOnThrough("a1")
    user.gOnly.value = true

    val lists = user.lists()
    assertTrue("S U1 >1:a2 >2:D U2" in lists && "A a1" in lists, lists.toString())
    assertEquals("D, search, next, 2 of 2", user.spoken("D"))
  }

  @Test
  fun underAFilterASearchForLaterFollowsTheListedPostsOfTheSearchLeft() {
    val user = user()
    user.opens("A")
    user.keeps("a1", "a2")
    user.opensForLater("D")
    user.swipesOnThrough("a1")
    user.likes("U3")
    assertTrue("A a1 a2 >1:D" in user.lists(QueueFilter.Unseen), user.lists(QueueFilter.Unseen).toString())
    assertEquals("D, search, next, 2 of 2, found on U3", user.spoken("D"))
  }

  @Test
  fun aSearchThatComesUpAgainKeepsItsFindsUnderItsDivider() {
    val user = user()
    user.opens("A")
    user.keeps("a1")
    user.swipesOnThrough("a1")
    user.swipesBackThrough("A")
    user.opens("B")
    user.keeps("b1", "b2")
    user.swipesOnThrough("b1")
    assertTrue("A >1:b2 a1" in user.lists(), user.lists().toString())
    user.swipesBackThrough("B", "A")
    assertTrue("B >1:b2 b1" in user.lists(), user.lists().toString())
    user.swipesOnThrough("B", "b1", "b2", "A", "a1", "U3")
  }

  @Test
  fun afterASwipeOnOutOfASearchForLaterItsFindsStandWhereItStood() {
    val user = user()
    user.opensForLater("C")
    user.swipesOnThrough("U4", "C")
    user.keeps("c1", "c2")
    user.swipesOnThrough("c1")
    assertTrue("S U1 U2 U3 U4 >1:c2" in user.lists(), user.lists().toString())
    assertEquals("c2, kept from C, next, 1 of 1, after the posts of S", user.spoken("c2"))
  }

  @Test
  fun aSearchForLaterStandsAfterThePostsOfTheSourceItWaitsFor() {
    val user = user()
    user.opensForLater("C")
    assertEquals(listOf("S U1 U2 U3 U4 >1:C", "T U5 U6"), user.lists())
    assertEquals(listOf("S U1 U2 U3 U4 >1:C", "T U5 U6"), user.lists(QueueFilter.Unseen))

    user.opens("A")
    user.keeps("a1")
    user.opensForLater("D")
    assertEquals(listOf("S U1 U2 U3 >1:a1 >2:D U4 >3:C", "T U5 U6"), user.lists(QueueFilter.Unseen))
    assertTrue("A >1:a1 >2:D" in user.lists(), user.lists().toString())
    user.swipesOnThrough("a1", "D", "U3", "U4", "C")
  }

  @Test
  fun underAFilterTheFindsFollowTheItemsListedThereAndAreNotCounted() {
    val user = user()
    user.item("U2").markLater()
    user.chooses("U2")
    user.opens("A")
    user.keeps("a1")
    user.goesBack()
    user.chooses("U4")

    assertEquals(listOf("S U2 >1:a1"), user.lists(QueueFilter.Later))
    assertEquals(listOf("S · 1 later"), user.counts(QueueFilter.Later))
    assertEquals(user.ids(listOf("U2")), user.listed(QueueFilter.Later).run?.ids)
    assertTrue("A a1" in user.lists(QueueFilter.Unseen), "its item isn't listed, so it stands in its own block")
    assertTrue("S U1 U2 >1:a1 U3 U4" in user.lists(QueueFilter.Kept))
  }

  @Test
  fun duringARunTheItemShownAndThoseToReturnToStayListedUncounted() {
    val user = user()
    user.startsRun(KeptRunKind.Unseen, listOf("U1", "U2", "U3", "U4", "U5", "U6"), at = "U3")
    user.likes("U3")
    user.opens("A")
    user.keeps("a1")

    assertEquals(
      setOf("S U1 U2 U3 >1:a1 U4", "A", "T U5 U6"),
      user.lists(QueueFilter.Unseen).toSet(),
    )
    val source = user.wall(QueueFilter.Unseen).single { it.divider.title == "S" }
    assertEquals("4 unseen", source.divider.counts.first(), "U1, U2, a1 and U4")
  }

  private fun PhoneUser.tapsListed(name: String, filter: QueueFilter) {
    val posts = listed(filter)
    val blocks = wall(filter)
    val wall = Wall(posts, blocks, WallCounts(0, 0, 0, 0), emptyMap(), wayBack = null, wallFinds().staysListed)
    val items = blocks.flatMap { block -> listOfNotNull(block.divider.source?.tab) + block.tiles.map { it.tab } }
    wallActions(tabs, ClosedTabUndo(tabs), wall = { wall }).tap(items.single { nameOf(it) == name })
  }

  private fun userInARunWhosePostWasSeen() = user().apply {
    startsRun(KeptRunKind.Unseen, listOf("U1", "U2", "U3", "U4", "U5", "U6"), at = "U3")
    likes("U3")
  }

  @Test
  fun aTapUnderAFilterOnAnItemThatStaysListedForTheRunGoesOnWithIt() {
    val onItsPost = userInARunWhosePostWasSeen()
    onItsPost.tapsListed("U3", QueueFilter.Unseen)
    assertEquals("U3", onItsPost.shown)
    assertEquals("3 of 6", onItsPost.runFigures)
    onItsPost.swipesOnThrough("U4", "U5")

    for (item in listOf("U3", "A")) {
      val onAFind = userInARunWhosePostWasSeen()
      onAFind.opens("A")
      onAFind.keeps("a1")
      onAFind.tapsListed(item, QueueFilter.Unseen)
      assertEquals(item, onAFind.shown)
      onAFind.swipesOnThrough("a1", "U3", "U4")
      assertEquals("4 of 6", onAFind.runFigures)
    }
  }

  @Test
  fun aTapUnderAllOrOnASourceTheRunDoesNotReturnToEndsTheRun() {
    for ((item, filter) in listOf("U3" to QueueFilter.All, "S" to QueueFilter.Unseen)) {
      val user = userInARunWhosePostWasSeen()
      user.tapsListed(item, filter)
      assertEquals(item, user.shown)
      assertNull(user.tabs.keptRunKindUnderWay())
    }
  }

  @Test
  fun aTapOnAFindShowsItThenTheOthersAndTheRunGoesOn() {
    val user = user()
    user.startsRun(KeptRunKind.Unseen, listOf("U1", "U2", "U3", "U4", "U5", "U6"), at = "U3")
    user.opens("A")
    user.keeps("a1", "a2", "a3")
    user.goesBack()
    val queue = user.tabs.tabs.value
    for (filter in listOf(QueueFilter.All, QueueFilter.Unseen)) {
      user.taps("a2", filter)
      assertEquals("a2", user.shown)
      assertEquals(queue, user.tabs.tabs.value)
      assertEquals("U3", user.goesBack())
    }
    user.taps("a2")
    user.swipesOnThrough("a1", "a3", "U3")
    assertEquals("3 of 6", user.runFigures)
    user.swipesOnThrough("U4")
    assertEquals("4 of 6", user.runFigures)
  }

  @Test
  fun aTapUnderAnotherFilterStartsItsRunAtThePostTheFindStandsAfter() {
    val user = user()
    user.opens("A")
    user.keeps("a1", "a2")
    user.goesBack()
    user.chooses("U5")
    user.taps("a2", QueueFilter.Unseen)
    assertEquals(KeptRunKind.Unseen, user.tabs.keptRunKindUnderWay())
    user.swipesOnThrough("a1", "U3", "U4")
  }

  @Test
  fun aTapUnderAnyFilterShowsTheOtherFindsThenTheRunToItsEnd() {
    val goesOn = mapOf(
      QueueFilter.Kept to listOf("a1", "U3", "U4", "U5", "U6", "end"),
      QueueFilter.Unseen to listOf("a1", "U3", "U4", "U6", "end"),
      QueueFilter.Later to listOf("a1", "U3", "U5", "end"),
    )
    for ((filter, next) in goesOn) {
      val user = user()
      user.opens("A")
      user.keeps("a1", "a2")
      user.goesBack()
      user.chooses("U1")
      if (filter == QueueFilter.Later) user.item("U3").markLater()
      user.item("U5").markLater()
      user.taps("a2", filter)
      assertEquals(next, List(next.size) { user.swipesOn() }, "$filter: ${user.lists(filter)}")
    }
  }

  @Test
  fun inASearchTheFindsStandUnderTheItemsItListsAndOnlyThoseItMatchesAreCounted() {
    val user = user()
    user.opens("A")
    user.keeps("a1", "a3")
    user.goesBack()

    assertEquals(listOf("S U3 >1:a1 >2:a3"), user.lists(query = "3"))
    assertEquals(listOf("S · 2 found"), user.counts(QueueFilter.All, query = "3"))
    for (filter in listOf(QueueFilter.Kept, QueueFilter.Unseen)) {
      assertEquals(listOf("S U3 >1:a1 >2:a3"), user.lists(filter, query = "3"))
      assertEquals(user.ids(listOf("U3", "a3")).toSet(), user.listed(filter, query = "3").run?.ids?.toSet())
    }
    assertEquals(listOf("A a1"), user.lists(query = "a1"), "its item isn't listed, so it stands in its own block")
  }

  @Test
  fun aTapInASearchGoesOnThroughThePostsItFoundToTheEnd() {
    val user = user()
    user.opens("A")
    user.keeps("a1", "a2")
    user.goesBack()
    user.chooses("U1")
    user.taps("a2", QueueFilter.Unseen, query = "U")
    user.swipesOnThrough("a1", "U3", "U4", "U5", "U6", "end")
  }

  @Test
  fun aSearchToComeThatStandsUnderAnItemIsNotAlsoASourceFound() {
    val user = user()
    user.opensForLater("C")
    user.opensForLater("unrelated")
    val query = "C"
    val listed = user.itemsListed(QueueFilter.All, query)
    assertEquals(1, listed.count { it == user.item("C").id }, user.lists(query = query).toString())
  }

  @Test
  fun aTapUnderAllEndsARunThatTheItemIsNotIn() {
    val user = user()
    user.keeps("r1")
    user.startsRun(KeptRunKind.Kept, listOf("U5", "U6"), at = "U5")
    assertEquals(listOf("S U1 U2 U3 >1:r1 U4", "T U5 U6"), user.lists())
    user.taps("r1")
    assertNull(user.tabs.keptRunKindUnderWay())
    user.swipesOnThrough("U3", "U4")
  }

  @Test
  fun aTapUnderAllOnceTheRunIsOverGoesOnThroughTheQueueFromTheItemTheFindWasFoundOn() {
    val user = user()
    user.keeps("r1", "r2")
    user.startsRun(KeptRunKind.Unseen, listOf("U5"), at = "U5")
    user.dragsDown("U5")
    assertTrue(user.tabs.keptRunOver())
    user.taps("r1")
    user.upNext.itemShown(user.tabs.active.value, user.tabs.activeTab.top)
    assertFalse(user.tabs.keptRunOver())
    user.swipesOnThrough("r2", "U3", "U4")
  }

  private fun userWithFindsOnAnItemThatIsNotListed(closed: Boolean): PhoneUser {
    val item = if (closed) "r0" else "x1"
    val user = PhoneUser(item, "S" to listOf("U1", item, "U2", "U3"))
    user.keeps("r1", "r2", "r3")
    user.chooses("U3")
    if (closed) user.closes(item) else user.gOnly.value = true
    return user
  }

  @Test
  fun aTapOnAFindOfAHiddenOrClosedItemShowsTheOthersThenWhatIsListedAfterThem() {
    for (closed in listOf(false, true)) {
      for (filter in listOf(QueueFilter.All, QueueFilter.Kept, QueueFilter.Unseen)) {
        val user = userWithFindsOnAnItemThatIsNotListed(closed)
        assertTrue("S U1 >1:r1 >2:r2 >3:r3 U2 U3" in user.lists(filter), "$filter: ${user.lists(filter)}")
        user.taps("r2", filter)
        user.swipesOnThrough("r1", "r3", "U2", "U3")
      }
    }
  }

  @Test
  fun aTapDuringARunOnAFindOfAnItemTheRunLacksShowsTheOthersBeforeTheRunGoesOn() {
    val user = userWithFindsOnAnItemThatIsNotListed(closed = false)
    user.startsRun(KeptRunKind.Unseen, listOf("U1", "U2", "U3"), at = "U3")
    user.taps("r1", QueueFilter.Unseen)
    user.swipesOnThrough("r2", "r3", "U2")
    assertEquals("2 of 3", user.runFigures)
  }

  @Test
  fun aTapOnAFindOfASeenItemThatStaysListedShowsTheOthersBeforeTheNextListedPost() {
    val user = user()
    user.startsRun(KeptRunKind.Kept, listOf("U1", "U2", "U3", "U4", "U5", "U6"), at = "U3")
    user.likes("U3")
    user.keeps("r1", "r2")
    assertEquals(listOf("S U1 U2 U3 >1:r1 >2:r2 U4", "T U5 U6"), user.lists(QueueFilter.Unseen))
    user.taps("r1", QueueFilter.Unseen)
    user.swipesOnThrough("r2", "U4", "U5")
  }

  @Test
  fun anItemThatOnlyStandsThereForThePathIsCountedUnderNoFilter() {
    val user = PhoneUser("U1", "S" to listOf("U1", "U2"), "T" to emptyList())
    user.chooses("T")
    user.tabs.open(keptPost("lone"), background = false)
    val lone = user.item("lone").id
    user.startsRun(KeptRunKind.Unseen, listOf("U1", "U2"), at = "U1")
    user.tabs.jumpTo(lone)
    assertEquals(setOf("S · 2 unseen", "No source"), user.counts(QueueFilter.Unseen).toSet())
    assertEquals(setOf("S · 2 kept", "No source"), user.counts(QueueFilter.Kept).toSet())
  }

  @Test
  fun aFindTheFilterListsIsCountedByTheDividerItStandsUnder() {
    val user = user()
    user.opens("A")
    user.keeps("a1", "a2")
    user.goesBack()
    user.item("a2").markLater()
    assertEquals(listOf("S · 5 unseen", "T · 2 unseen"), user.counts(QueueFilter.Unseen))
    assertEquals(7, user.listed(QueueFilter.Unseen).run?.ids?.size)
    assertTrue("A" in user.counts(QueueFilter.All), user.counts(QueueFilter.All).toString())
  }

  @Test
  fun onAnyWalkThePageListsEachFindOnceAndATapShowsTheOthersOfItsItemInTheListedOrder() {
    repeat(400) { seed ->
      val random = Random(seed)
      val user = user(at = "U5")
      repeat(25) { user.takesAStep(random, it) }
      for (filter in QueueFilter.entries) {
        for (query in listOf(null, "a", "p", "1", "U", "s")) {
          val items = user.itemsListed(filter, query)
          assertEquals(items.distinct(), items, "seed $seed lists an item twice under $filter, searching for $query")
        }
      }
      assertEquals(user.everyFindToCome(), user.finds(QueueFilter.All).mapTo(HashSet()) { it.tab.id }, "seed $seed")

      for (kind in KeptRunKind.entries) {
        val filter = QueueFilter.valueOf(kind.name)
        val inTheRun = user.listed(filter).run?.ids.orEmpty().size
        assertEquals(inTheRun, user.postsCounted(filter), "seed $seed, $filter: ${user.counts(filter)}")
      }

      val filter = QueueFilter.entries.random(random)
      val listed = user.lists(filter)
      val siblings = user.siblingFinds(filter).filter { it.size > 1 }.randomOrNull(random) ?: return@repeat
      val tapped = siblings.random(random)
      user.taps(tapped, filter)
      assertEquals(tapped, user.shown)
      user.upNext.itemShown(user.tabs.active.value, user.tabs.activeTab.top)
      val next = generateSequence { user.swipesOn().takeIf { it != "end" } }.take(100).toList()
      val others = siblings - tapped
      val walk = "seed $seed: $tapped under $filter in $listed shows $next"
      assertEquals(others, next.filter { it in others }.distinct(), walk)
    }
  }

  private fun PhoneUser.itemsListed(filter: QueueFilter, query: String?): List<TabId> {
    val posts = listed(filter, query)
    val parts = wallParts(posts, wall(filter, query), facts(), ClosedRows(emptyList(), hidden = 0))
    val topLines = parts.filterIsInstance<WallFoundSource>().mapNotNull { it.divider.source?.tab?.id }
    return topLines + parts.filterIsInstance<WallBlock>().flatMap { it.tiles }.map { it.tab.id }
  }

  private fun PhoneUser.postsCounted(filter: QueueFilter): Int = wall(filter).sumOf { block ->
    block.divider.counts.firstNotNullOfOrNull { it.removeSuffix(" ${filter.name.lowercase()}").toIntOrNull() } ?: 0
  }

  private fun PhoneUser.everyFindToCome(): Set<TabId> {
    val now = checkNotNull(tabs.moves.pathNow)
    val toCome = now.path.finds.all.filter { it.isToCome && now.queue.shows(it.id) }
    return toCome.mapTo(HashSet()) { it.id } - tabs.active.value
  }

  private fun PhoneUser.siblingFinds(filter: QueueFilter): List<List<String>> {
    val foundOn = checkNotNull(tabs.moves.path).finds.all.filter { it.isToCome }.associate { it.id to it.on }
    return finds(filter).filter { it is WallFoundPost && !it.place.onAFind }
      .groupBy({ foundOn[it.tab.id] }) { nameOf(it.tab) }.values.toList()
  }

  private fun PhoneUser.takesAStep(random: Random, step: Int) {
    when (random.nextInt(12)) {
      0, 1, 2 -> keeps(if (random.nextInt(5) == 0) "x$step" else "p$step")
      3 -> opens("A$step")
      4 -> opensForLater("L$step")
      5, 6 -> goesBack()
      7 -> swipesOn()
      8 -> swipesBack()
      9 -> (names() - "Browse" - shown).randomOrNull(random)?.let(::closes)
      10 -> gOnly.value = !shown.startsWith("x") && random.nextBoolean()
      else -> {
        val posts = listed(QueueFilter.Unseen).toGoThrough(QueueFilter.Unseen).map(::nameOf)
        posts.randomOrNull(random)?.let { startsRun(KeptRunKind.Unseen, posts, at = it) }
      }
    }
    upNext.dismiss()
  }

  @Test
  fun aTapOnASearchForLaterGoesOnFromTheLastPostOfItsSource() {
    val user = user(at = "U1")
    user.opensForLater("C")
    user.opensForLater("D")
    user.taps("C")
    user.swipesOnThrough("D", "T", "U5")

    val inARun = user(at = "U1")
    inARun.opensForLater("C")
    inARun.item("U4").markLater()
    inARun.taps("C", QueueFilter.Unseen)
    inARun.swipesOnThrough("U5", "U6")
  }

  @Test
  fun aSearchForLaterWithNoListedPostOfItsSourceStartsTheRunAtTheNextListedPost() {
    val user = user(at = "U4")
    user.startsRun(KeptRunKind.Kept, listOf("U1", "U2", "U3", "U4", "U5", "U6"), at = "U4")
    user.opensForLater("C")
    for (post in listOf("U1", "U2", "U3", "U4")) user.item(post).markLater()
    assertEquals(listOf("S U4 >1:C", "T U5 U6"), user.lists(QueueFilter.Unseen))
    user.taps("C", QueueFilter.Unseen)
    user.swipesOnThrough("U5", "U6")
  }

  @Test
  fun whatIsFoundOnTheLastPostComesAfterATapOnTheSearchThatWaitsForItsSource() {
    val user = user(at = "U4")
    user.keeps("r1")
    user.opensForLater("C")
    user.chooses("U1")
    user.taps("C")
    user.swipesOnThrough("r1", "U4")
  }

  @Test
  fun aTapOnAnyOtherTileLeavesTheFindsAfterTheirItem() {
    val user = user()
    user.keeps("r1")
    user.chooses("U6")
    assertEquals(listOf("T U5 U6", "S U1 U2 U3 >1:r1 U4"), user.lists())
  }

  @Test
  fun withGOnlyOnAHiddenFindIsNotListedAndAHiddenItemsFindsStandInItsPlace() {
    val user = PhoneUser("x1", "S" to listOf("U1", "x1", "U2"))
    user.keeps("r1", "x2")
    user.chooses("U2")
    assertTrue("S U1 x1 >1:r1 >2:x2 U2" in user.lists(), user.lists().toString())
    user.gOnly.value = true
    assertEquals(listOf("S U1 >1:r1 U2"), user.lists())
    val find = user.wall(QueueFilter.All).flatMap { it.tiles }.single { it is WallFoundPost }
    assertEquals("r1, kept from S, next, 1 of 1", find.spoken)
  }

  @Test
  fun aTapWithGOnlyOnLeavesAHiddenFindWhereItWas() {
    val user = user()
    user.keeps("r1", "x2", "r3", "r4")
    user.gOnly.value = true
    user.taps("r1")
    user.gOnly.value = false
    user.swipesOnThrough("x2", "r3", "r4", "U3")
  }

  @Test
  fun talkBackHearsWhatAFindWasFoundOnAndItsPlaceInTheOrder() {
    val user = user()
    user.keeps("r1")
    user.opensForLater("C")

    val finds = user.wall(QueueFilter.All).flatMap { it.tiles }.filter { it !is WallTile }
    assertEquals(
      listOf("r1, kept from S, next, 1 of 2, found on U3", "C, search, next, 2 of 2, after the posts of S"),
      finds.map { it.spoken },
    )
  }

  private fun PhoneUser.holds(find: String, undo: ClosedTabUndo = ClosedTabUndo(tabs)): WallHold {
    val actions = wallActions(tabs, undo)
    val post = finds(QueueFilter.All).filterIsInstance<WallFoundPost>().single { nameOf(it.tab) == find }
    return actions.holdOf(post.tile, blurAdult = false)
  }

  @Test
  fun theSheetOfAFindHasTheLineAndEntriesOfAnyOtherTile() {
    val user = user()
    user.keeps("r1")
    val sheet = user.holds("r1")
    assertEquals("from S", sheet.line.text)
    assertEquals(listOf("Close"), sheet.entries.map { it.label })

    user.item("r1").markLater()
    assertEquals(listOf("Mark unseen", "Close"), user.holds("r1").entries.map { it.label })
  }

  @Test
  fun aFindClosedFromItsSheetLeavesTheNumbersWithoutAGapAndUndoPutsItBackWithItsOwn() {
    for (find in listOf("a1", "b1", "b2", "a2")) {
      val user = user()
      user.findsTwoDeepLeftWithBack()
      val before = user.lists()
      val undo = ClosedTabUndo(user.tabs)

      user.holds(find, undo).entries.single { it.label == "Close" }.choose()

      val left = user.finds(QueueFilter.All)
      assertFalse(find in left.map { user.nameOf(it.tab) })
      assertEquals(listOf(1, 2, 3), left.map { it.place.number }.sorted(), "without $find")

      undo.undo()
      assertEquals(before, user.lists(), "$find is back")
    }
  }

  private fun TabsController.keptRunKindUnderWay(): KeptRunKind? =
    saved().path?.run?.kind
}
