package dev.marzahn.sankaku.features.grid

import androidx.paging.PagingData
import androidx.paging.PagingDataEvent
import androidx.paging.PagingDataPresenter
import dev.marzahn.sankaku.api.LOGIN_BASE
import dev.marzahn.sankaku.api.RateLimiter
import dev.marzahn.sankaku.auth.AuthSession
import dev.marzahn.sankaku.auth.SignInResult
import dev.marzahn.sankaku.shell.ScreenShown
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.testing.mockEngine
import dev.marzahn.sankaku.testing.testTokens
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.assertEquals

internal data class Asked(val path: String, val cursor: String?, val signedIn: Boolean)

@OptIn(ExperimentalCoroutinesApi::class)
internal class TabLoadsFixture {
  private val dispatcher = StandardTestDispatcher()
  private val scope = CoroutineScope(SupervisorJob() + dispatcher)
  private val requests = mutableListOf<Asked>()
  private var held: CompletableDeferred<Unit>? = null

  var postFails = false

  val koin = TestKoin(
    dispatcher = dispatcher,
    overrides = { single { RateLimiter(limits = emptyMap()) } },
  ) { mockEngine(dispatcher) { answer(it) } }

  val session: AuthSession get() = koin.get()

  fun start(signedIn: Boolean) {
    Dispatchers.setMain(dispatcher)
    koin.start(tokens = if (signedIn) testTokens() else null)
  }

  fun stop() {
    scope.cancel()
    koin.stop()
    Dispatchers.resetMain()
  }

  fun settle() = dispatcher.scheduler.runCurrent()

  fun show(screen: ScreenShown) {
    screen.enter()
    settle()
  }

  fun hide(screen: ScreenShown) {
    screen.leave()
    settle()
  }

  fun holdAnswers() {
    held = CompletableDeferred()
  }

  fun answerHeld() {
    held?.complete(Unit)
    held = null
    settle()
  }

  fun asked(path: String): List<Asked> = requests.filter { it.path == path }

  fun forgetAsked() = requests.clear()

  fun signOut() {
    scope.launch { session.signOut() }
    settle()
  }

  fun signIn() {
    val result = scope.async { session.signIn("tester", "password") }
    settle()
    assertEquals(SignInResult.Ok, result.getCompleted())
  }

  fun <T : Any> list(pages: Flow<PagingData<T>>): ShownList<T> = ShownList(pages, scope).also { settle() }

  private suspend fun MockRequestHandleScope.answer(request: HttpRequestData): HttpResponseData {
    val path = request.url.encodedPath
    val cursor = request.url.parameters["next"]
    requests += Asked(path, cursor, signedIn = HttpHeaders.Authorization in request.headers)
    held?.await()
    val body = when {
      request.url.host == Url(LOGIN_BASE).host -> LOGIN_OK
      path.endsWith("/sso/token-exchange") -> EXCHANGED_TOKENS
      path == POSTS -> postsPage(cursor?.removePrefix("c")?.toInt() ?: 0)
      path == FOLLOWED -> followedPage(request.url.parameters["page"]?.toInt() ?: 1)
      path == SERIES -> SERIES_JSON
      path == BOOKS -> BOOKS_JSON
      path == POST && !postFails -> postJson("p1")
      else -> return respondError(HttpStatusCode.InternalServerError)
    }
    return respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
  }

  companion object {
    const val POSTS = "/v2/posts/keyset"
    const val FOLLOWED = "/users/followings"
    const val SERIES = "/graphql"
    const val BOOKS = "/poolseriesv2"
    const val POST = "/posts/p1"
    const val FOLLOWED_PAGES = 3

    private const val POST_PAGES = 6
    private const val FOLLOWED_PAGE_SIZE = 40

    private const val LOGIN_OK = """{ "success": true, "access_token": "login-token", "refresh_token": "login-refresh",
      "token_type": "Bearer", "current_user": { "id": 42, "name": "tester" } }"""

    private const val EXCHANGED_TOKENS = """{ "success": true, "access_token": "access", "access_token_ttl": 604800,
      "refresh_token": "refresh", "refresh_token_ttl": 7776000, "token_type": "Bearer",
      "current_user": { "id": "42", "name": "tester", "avatar_url": null, "mfa_method": 0 } }"""

    private const val SERIES_JSON = """{ "data": { "series": { "id": "s1", "name_en": "Series", "pool_count": 1,
      "books": [ { "id": "b1", "name_en": "Book", "rating": "s", "post_count": 2, "sequence": 1 } ] } } }"""

    private const val BOOKS_JSON = """{ "series": { "data": [] }, "pools": { "meta": {}, "data": [
      { "id": "b1", "name_en": "Book", "rating": "s", "status": "active", "post_count": 2 } ] } }"""

    private fun postJson(id: String) =
      """{ "id": "$id", "md5": "md5-$id", "rating": "s", "status": "active", "file_type": "image/png", "tags": [] }"""

    private fun postsPage(page: Int): String {
      val next = if (page < POST_PAGES) "\"c${page + 1}\"" else "null"
      val posts = listOf("on-page-$page", "second-on-page-$page").joinToString(transform = ::postJson)
      return """{ "meta": { "next": $next, "prev": null }, "data": [$posts] }"""
    }

    private fun followedPage(page: Int): String {
      val tags = if (page < FOLLOWED_PAGES) FOLLOWED_PAGE_SIZE else 1
      return (1..tags).joinToString(",", """{ "list": [""", "] }") {
        """{ "id": "$page-$it", "name": "tag_${page}_$it", "tagName": "tag_${page}_$it", "type": 0 }"""
      }
    }
  }
}

internal class ShownList<T : Any>(pages: Flow<PagingData<T>>, scope: CoroutineScope) {
  private val presenter = object : PagingDataPresenter<T>(
    Dispatchers.Main,
    (pages as? SharedFlow<PagingData<T>>)?.replayCache?.firstOrNull(),
  ) {
    override suspend fun presentPagingDataEvent(event: PagingDataEvent<T>) = Unit
  }

  val shownAtFirst: List<T> = presenter.snapshot().items

  val items: List<T> get() = presenter.snapshot().items

  private val collecting: Job = scope.launch { pages.collectLatest(presenter::collectFrom) }

  fun leave() = collecting.cancel()
}
