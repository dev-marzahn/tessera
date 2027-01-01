package dev.marzahn.sankaku.features.post

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.marzahn.sankaku.api.RateLimiter
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.features.books.rememberBookOf
import dev.marzahn.sankaku.testing.CompositionWithoutUi
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.testing.composeWithoutUi
import dev.marzahn.sankaku.testing.mockEngine
import dev.marzahn.sankaku.testing.respondJson
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class DetailsLoadOnScreenTest {
  private val dispatcher = StandardTestDispatcher()
  private val asked = mutableListOf<String>()
  private var open by mutableStateOf(false)
  private val post = PostDto(
    id = "child",
    md5 = "md5",
    rating = "s",
    status = "active",
    parentId = "parent",
    hasChildren = true,
    inVisiblePool = true,
  )

  private val fixture = TestKoin(
    dispatcher = dispatcher,
    overrides = { single { RateLimiter(limits = emptyMap()) } },
  ) {
    mockEngine(dispatcher) { request ->
      val path = request.url.encodedPath
      asked += "$path ${request.url.parameters["tags"].orEmpty()}".trim()
      respondJson(
        if (path.endsWith("/pools")) {
          """[{ "id": 12, "name_en": "The book", "rating": "s" }]"""
        } else {
          """{ "meta": { "next": null, "prev": null }, "data": [] }"""
        },
      )
    }
  }

  @BeforeTest
  fun start() = fixture.start()

  @AfterTest
  fun stop() = fixture.stop()

  private fun CompositionWithoutUi.open(on: Boolean) = change { open = on }

  @Test
  fun theFamilyStripsAskNothingWhileClosedAndOnceEachWhenOpened() = runTest(dispatcher) {
    val details = composeWithoutUi {
      familyStrips(post, fixture.get()).forEach { rememberStripLoad(post.id, listOf("rating:s"), { open }, it.load) }
    }
    assertEquals(emptyList(), asked)

    details.open(true)
    details.open(false)
    details.open(true)

    assertEquals(
      listOf("/v2/posts/keyset id:parent rating:s", "/v2/posts/keyset parent:child rating:s"),
      asked.sorted(),
    )
  }

  @Test
  fun aPostWithNoParentOrChildrenHasNoStripToAskFor() {
    assertEquals(emptyList(), familyStrips(post.copy(parentId = null, hasChildren = false), fixture.get()))
  }

  @Test
  fun theBookOfAPostIsAskedForOnceItsDetailsOpenAndOncePerPost() = runTest(dispatcher) {
    var shown by mutableStateOf(post)
    val details = composeWithoutUi {
      rememberBookOf(shown, signedIn = false, locked = true, onScreen = { open }, books = fixture.get())
    }
    assertEquals(emptyList(), asked)

    details.open(true)
    listOf(post.copy(id = "other"), post).forEach { details.change { shown = it } }

    assertEquals(listOf("/post/child/pools", "/post/other/pools"), asked)
  }
}
