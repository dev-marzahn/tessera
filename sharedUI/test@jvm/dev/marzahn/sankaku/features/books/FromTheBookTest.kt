package dev.marzahn.sankaku.features.books

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.TabsNavigator
import dev.marzahn.sankaku.api.RateLimiter
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.features.post.PostDetails
import dev.marzahn.sankaku.tabs.TabsController
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.testing.mockEngine
import dev.marzahn.sankaku.testing.settleWith
import dev.marzahn.sankaku.ui.theme.SankakuTheme
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.StandardTestDispatcher
import java.util.Collections
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("books")
class FromTheBookTest {
  private val dispatcher = StandardTestDispatcher()
  private val tabs = TabsController().apply { open(Route.Grid(listOf("scenery")), background = false) }
  private val navigator = TabsNavigator(tabs)
  private val booksAsked: MutableList<String> = Collections.synchronizedList(mutableListOf())
  private val opened = mutableListOf<String>()

  private val page = PostDto(id = "4012", md5 = "fixture-md5", rating = "s", status = "active", inVisiblePool = true)

  private val fixture = TestKoin(
    dispatcher = dispatcher,
    overrides = {
      single { RateLimiter(limits = emptyMap()) }
      single<BookOpener> { BookOpener { book -> opened += "${book.id} ${book.title}" } }
    },
  ) {
    mockEngine(dispatcher) { request ->
      val path = request.url.encodedPath
      if (path.startsWith("/posts/")) return@mockEngine respondError(HttpStatusCode.NotFound)
      val body = when {
        path.startsWith("/post/") && path.endsWith("/pools") -> {
          booksAsked += path.removePrefix("/post/").removeSuffix("/pools")
          """[ { "id": 11, "name_en": "Explicit edition", "rating": "e" },
            { "id": 12, "name_en": "The book", "rating": "s" } ]"""
        }
        path == "/v2/posts" -> "[]"
        else -> """{ "meta": { "next": null }, "data": [] }"""
      }
      respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
    }
  }

  @BeforeTest
  fun startFixtureKoin() = fixture.start()

  @AfterTest
  fun stop() = fixture.stop()

  private fun ComposeUiTest.settle() = settleWith(dispatcher)

  @Test
  fun aBooksPageShowsItsBookAndAClickOpensIt() = runDesktopComposeUiTest(effectContext = dispatcher) {
    setContent { SankakuTheme { PostDetails(page, navigator = navigator, tabs = tabs) } }
    settle()

    assertEquals(listOf("4012"), booksAsked.toList(), "one request, with the post's id")
    onNodeWithContentDescription(ROW).performClick()
    assertEquals(listOf("12 The book"), opened)
    onNodeWithContentDescription(ROW).performMouseInput {
      moveTo(center)
      press(MouseButton.Tertiary)
      release(MouseButton.Tertiary)
    }
    settle()
    assertEquals(listOf("12 The book"), opened)
    assertEquals(Route.Book("12", "The book", cover = null, rating = "s"), tabs.tabs.value.last().top)
  }

  @Test
  fun aPostInNoBookShowsNothingAndAsksNothing() = runDesktopComposeUiTest(effectContext = dispatcher) {
    setContent { SankakuTheme { PostDetails(page.copy(inVisiblePool = false), navigator = navigator, tabs = tabs) } }
    settle()
    assertTrue(onAllNodesWithText("From the book").fetchSemanticsNodes().isEmpty())
    assertTrue(booksAsked.isEmpty())
  }

  @Test
  fun aDesktopIdFindsItsBookToo() = runDesktopComposeUiTest(effectContext = dispatcher) {
    setContent { SankakuTheme { PostDetails(page.copy(id = "aB3dE5gH7jK"), navigator = navigator, tabs = tabs) } }
    settle()
    onNodeWithContentDescription(ROW).assertExists()
    assertEquals(listOf("aB3dE5gH7jK"), booksAsked.toList())
  }

  @Test
  fun closedDetailsAskNothingAndOpenedOnesAskOncePerPost() = runDesktopComposeUiTest(effectContext = dispatcher) {
    var open by mutableStateOf(false)
    var shown by mutableStateOf(page)
    setContent {
      SankakuTheme {
        Box(if (open) Modifier else Modifier.height(0.dp)) { PostDetails(shown, navigator = navigator, tabs = tabs) }
      }
    }
    mainClock.advanceTimeBy(300)
    settle()
    assertTrue(booksAsked.isEmpty(), "a sheet at peek or a closed panel asks nothing")

    open = true
    settle()
    onNodeWithContentDescription(ROW).assertExists()
    shown = page.copy(id = "4013")
    settle()
    assertEquals(2, booksAsked.size)
    shown = page
    settle()
    onNodeWithContentDescription(ROW).assertExists()
    assertEquals(listOf("4012", "4013"), booksAsked.toList())
  }

  private companion object {
    const val ROW = "From the book The book"
  }
}
