package dev.marzahn.sankaku.features.grid

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import dev.marzahn.sankaku.ActiveTab
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.auth.AuthSession
import dev.marzahn.sankaku.data.GridPresets
import dev.marzahn.sankaku.queue.TodayStore
import dev.marzahn.sankaku.tabs.TabsController
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.testing.testTokens
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.jupiter.api.Tag
import org.koin.core.context.GlobalContext
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue
import dev.marzahn.sankaku.testing.OFF_THREAD_WAIT_TIMEOUT_MS
import dev.marzahn.sankaku.testing.awaitUntil

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("grid")
class LikedTodayGridTest {
  private val ids = List(20) { "f$it" }
  private val likedHere = listOf("f0", "f1", "f2", "f4")
  private val favourites = GridPresets.favourites("tester")

  private fun page() = ids.joinToString(",", """{"meta":{"next":null,"prev":null},"data":[""", "]}") { id ->
    """{"id":"$id","md5":"md5-$id","rating":"s","status":"active","file_type":"image/png","width":300,"height":300,""" +
      """"preview_width":300,"preview_height":300}"""
  }

  private val fixture = TestKoin(tokens = testTokens()) {
    MockEngine { request ->
      if (request.url.host == "sankakuapi.com" && request.url.encodedPath == "/v2/posts/keyset") {
        respond(page(), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
      } else {
        respondError(HttpStatusCode.NotFound)
      }
    }
  }

  private fun startFixtureKoin() = fixture.start()

  @AfterTest
  fun stop() = fixture.stop()

  private fun favouritesGrid(tags: List<String> = favourites, test: ComposeUiTest.() -> Unit) {
    startFixtureKoin()
    val koin = GlobalContext.get()
    runBlocking { koin.get<AuthSession>().restore() }
    val today = koin.get<TodayStore>()
    likedHere.forEach { today.liked(it, on = true) }
    val tabs = koin.get<TabsController>()
    val route = Route.Grid(tags)
    tabs.open(route, background = false)
    tabs.tabs.value.filter { it.top != route }.forEach { tabs.close(it.id) }
    val navigator = TabsNavigator(tabs)
    runDesktopComposeUiTest(width = 1200, height = 2000, effectContext = StandardTestDispatcher()) {
      setContent {
        SankakuTheme {
          val activeId = tabs.active.collectAsState().value
          val active = tabs.tabs.collectAsState().value.first { it.id == activeId }
          ActiveTab(active, tabs, navigator, rememberSaveableStateHolder()) { key ->
            NavEntry<NavKey>(key) { if (key is Route.Grid) GridScreen(key) }
          }
        }
      }
      awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { tagged(gridCellTag(0)).isNotEmpty() }
      test()
    }
  }

  private fun ComposeUiTest.tagged(prefix: String) =
    onAllNodes(SemanticsMatcher("tag starts with $prefix") {
      SemanticsProperties.TestTag in it.config && it.config[SemanticsProperties.TestTag].startsWith(prefix)
    }).fetchSemanticsNodes()

  @Test
  fun todayIsOverTheTopAndEarlierWhereTodaysFavouritesEnd() = favouritesGrid {
    val heading = onNodeWithTag("feed-heading-liked-today").assertIsDisplayed().getBoundsInRoot()
    onNodeWithText("Today · 4").assertIsDisplayed()
    val earlier = onNodeWithTag("feed-heading-earlier").assertIsDisplayed().getBoundsInRoot()
    val todays = (0..4).map { onNodeWithTag(gridCellTag(it)).getBoundsInRoot() }
    val older = (5..9).map { onNodeWithTag(gridCellTag(it)).getBoundsInRoot() }

    assertTrue(todays.all { heading.bottom <= it.top }, "Today is over every post")
    assertTrue(heading.right - heading.left > (todays[0].right - todays[0].left) * 3, "full-span")
    assertTrue(todays.all { it.bottom <= earlier.top }, "Earlier is below the last post favourited here today")
    assertTrue(older.all { earlier.bottom <= it.top }, "and above the posts favourited before")
    assertTrue(earlier.right - earlier.left > (todays[0].right - todays[0].left) * 3, "full-span")
  }

  @Test
  fun aNarrowerSearchOfTheFavouritesHasBothWithoutTheCount() = favouritesGrid(favourites + "scenery") {
    onNodeWithText("Today").assertIsDisplayed()
    onNodeWithTag("feed-heading-earlier").assertIsDisplayed()
  }

  @Test
  fun favouritesInAnotherOrderHasNeither() = favouritesGrid(listOf("order:popularity") + favourites) {
    assertTrue(tagged("feed-heading-").isEmpty())
    onNodeWithTag(gridCellTag(0)).assertIsDisplayed()
  }

  @Test
  fun unfavouritingTheLastOfTodaysLikesRemovesBothHeadings() = favouritesGrid {
    val today = GlobalContext.get().get<TodayStore>()
    runOnIdle { likedHere.drop(1).forEach { today.liked(it, on = false) } }
    waitForIdle()
    onNodeWithText("Today · 1").assertIsDisplayed()
    onNodeWithTag("feed-heading-earlier").assertIsDisplayed()

    runOnIdle { today.liked(likedHere.first(), on = false) }
    waitForIdle()

    assertTrue(tagged("feed-heading-").isEmpty(), "neither heading with nothing liked today")
    onNodeWithTag(gridCellTag(0)).assertIsDisplayed()

    runOnIdle { today.liked(likedHere.first(), on = true) }
    waitForIdle()
    onNodeWithText("Today · 1").assertIsDisplayed()
    onNodeWithTag("feed-heading-earlier").assertIsDisplayed()
  }
}
