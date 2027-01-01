package dev.marzahn.sankaku.features.books

import androidx.lifecycle.viewModelScope
import dev.marzahn.sankaku.auth.AuthSession
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.testing.mockEngine
import dev.marzahn.sankaku.testing.testTokens
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class ShelfAfterSignOutTest {
  private val dispatcher = UnconfinedTestDispatcher()
  private val fixture = TestKoin(tokens = testTokens(), dispatcher = dispatcher) {
    mockEngine(dispatcher) {
      respond(READING_JSON, headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
    }
  }

  @BeforeTest
  fun start() {
    Dispatchers.setMain(dispatcher)
    fixture.start()
  }

  @AfterTest
  fun stop() {
    fixture.stop()
    Dispatchers.resetMain()
  }

  @Test
  fun aSignOutWhileTheShelfIsntShownForgetsItsBooks() = runTest {
    val session = fixture.get<AuthSession>()
    val shelf = ContinueReadingViewModel(fixture.get(), session, fixture.get(), fixture.get())
    try {
      shelf.shown(true)
      assertEquals(listOf("r1"), shelf.books.value.map { it.id })
      shelf.shown(false)

      session.signOut()

      assertEquals(emptyList(), shelf.books.value.map { it.id })
    } finally {
      shelf.viewModelScope.cancel()
    }
  }

  private companion object {
    const val READING_JSON = """
      { "series": { "data": [] }, "pools": { "meta": {}, "data": [
        { "id": "r1", "name_en": "Reading", "rating": "s", "status": "active", "post_count": 3 }
      ] } }
    """
  }
}
