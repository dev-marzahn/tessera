package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.Route
import org.junit.jupiter.api.Tag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@Tag("queue")
class QueueWallTrackTest {
  private val tabs = TabsController()

  private fun block(search: String, posts: Int) {
    tabs.open(Route.Grid(listOf(search)), background = false)
    repeat(posts) { index ->
      val id = "$search$index"
      val post = Route.Post(id, md5 = null, originTags = emptyList(), label = id, rating = "s")
      tabs.openInBlock(listOf(Route.Grid(listOf(search), at = post.id), post))
    }
  }

  private val user = PhoneUser("U1", "S" to listOf("U1", "U2"))

  private fun trackWithFinds(columns: WallColumns): WallTrack {
    val listing = queueListing(
      user.tabs.tabs.value, emptyList(), inline = null, query = null, gOnly = false, seen = null, known = emptyMap(),
    )
    val facts = WallFacts(user.tabs.active.value, emptyMap(), null, { null }, user.tabs.tagType, keptTime = { null })
    val finds = WallFinds(checkNotNull(user.tabs.moves.pathNow), user.tabs.queueIndex())
    val wall = queueWall(WallPosts(listing, QueueFilter.All, query = null, facts), facts, finds)
    return WallTrack(wallRows(wall, columns), leastLineHeight = 50f, tileHeight = 100f)
  }

  @Test
  fun aSearchToComeIsATileAndAtALargeFontALineOfItsOwn() {
    user.keeps("r1")
    user.opensForLater("C")
    user.opensForLater("D")

    val tiles = trackWithFinds(WallColumns(3, largeFont = false))
    assertEquals(50f + 200f, tiles.height)
    assertEquals(4, tiles.placeAt(1f, viewport = 100).item)

    val lines = trackWithFinds(WallColumns(3, largeFont = true))
    assertEquals(50f + 100f + 50f + 50f, lines.height)
    assertEquals(listOf(50f, 150f, 200f), listOf(3, 4, 5).map(lines::topOf))
    assertEquals(5, lines.placeAt(1f, viewport = 100).item)
  }

  private fun track(current: String): WallTrack {
    tabs.activate(tabs.tabs.value.single { it.title == current }.id)
    val listing = queueListing(
      tabs.tabs.value, emptyList(), inline = null, query = null, gOnly = false, seen = null, known = emptyMap(),
    )
    val facts = WallFacts(tabs.active.value, emptyMap(), null, { null }, tabs.tagType, keptTime = { null })
    val wall = queueWall(WallPosts(listing, QueueFilter.All, query = null, facts), facts)
    return WallTrack(wallRows(wall, WallColumns(4, largeFont = false)), leastLineHeight = 50f, tileHeight = 100f)
  }

  @Test
  fun everyItemBelongsToTheBlockItIsDrawnIn() {
    block("a", posts = 5)
    block("b", posts = 0)
    block("c", posts = 4)

    val track = track(current = "a4")

    assertEquals(50f + 250f + 50f + 150f, track.height)
    val named = listOf(0, 1, 5, 6, 7, 8, 12).map { track.partOf(it).name }
    assertEquals(listOf("Browse", "A", "A", "A", "B", "C", "C"), named)
  }

  @Test
  fun aPlaceOnTheTrackIsARowAndTheWayIntoIt() {
    block("a", posts = 5)
    block("c", posts = 4)

    val track = track(current = "a4")

    val places = listOf(0f, 0.25f, 0.75f).map { track.placeAt(it, viewport = 50) }
    assertEquals(listOf(0 to 0f, 2 to 0f, 7 to 0f), places.map { it.item to it.offset })
    assertEquals(20f, track.placeAt(0.3f, viewport = 50).offset, absoluteTolerance = 0.01f)
  }

  @Test
  fun theEndOfTheTrackIsTheLastRowWhateverTheDividersMeasure() {
    block("a", posts = 5)
    block("b", posts = 0)
    block("c", posts = 4)

    val end = track(current = "a4").placeAt(1f, viewport = 120)

    assertEquals(9 to 0f, end.item to end.offset)
  }

  @Test
  fun anItemInsideARowStandsAtTheRowsTop() {
    block("a", posts = 5)

    val track = track(current = "a4")

    assertEquals(listOf(0f, 50f, 100f, 100f, 200f), listOf(0, 1, 2, 5, 6).map(track::topOf))
  }

  @Test
  fun theMarkStandsAtTheCurrentItemsRow() {
    block("a", posts = 5)

    assertEquals(75f, track(current = "A").currentCentre)
    assertEquals(250f, track(current = "a4").currentCentre)
  }

  @Test
  fun aWallWithoutTheCurrentItemHasNoMark() {
    assertNull(WallTrack(emptyList(), leastLineHeight = 50f, tileHeight = 100f).currentCentre)
  }
}
