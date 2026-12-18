package dev.marzahn.sankaku.data

import dev.marzahn.sankaku.Harness
import dev.marzahn.sankaku.api.BooksApi
import dev.marzahn.sankaku.api.dto.BookDto
import dev.marzahn.sankaku.api.dto.ReadingDto
import dev.marzahn.sankaku.api.dto.UserSummary
import dev.marzahn.sankaku.auth.InMemoryTokenStore
import dev.marzahn.sankaku.json
import dev.marzahn.sankaku.storedTokens
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class DeleteCounting(private val inner: TextFile) : TextFile by inner {
  var deletes = 0
    private set

  override fun delete() {
    deletes++
    inner.delete()
  }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ReadingProgressTest {
  private val answers = ArrayDeque<HttpStatusCode>()

  private var gate: CompletableDeferred<Unit>? = null

  private var held = false

  private var unreachable = false

  private fun TestScope.harness(signedIn: Boolean) = Harness(
    store = InMemoryTokenStore(if (signedIn) storedTokens() else null),
    dispatcher = StandardTestDispatcher(testScheduler),
  ) { request ->
    gate?.takeIf { request.method == HttpMethod.Put }?.let {
      held = true
      it.await()
    }
    if (unreachable && request.method == HttpMethod.Put) throw IOException("unreachable")
    val status = answers.removeFirstOrNull() ?: HttpStatusCode.OK
    json("""{ "success": ${status == HttpStatusCode.OK} }""", status)
  }

  private fun HttpRequestData.sequence() =
    Json.parseToJsonElement((body as TextContent).text).jsonObject["sequence"]!!.jsonPrimitive.content.toInt()

  private fun HttpRequestData.bookId() = url.encodedPath.removePrefix("/pools/").removeSuffix("/reading")

  private fun progress(h: Harness, file: TextFile, scope: CoroutineScope) = ReadingProgress(BooksApi(h.mainClient), h.session, h.connectivity, file, scope)

  private fun Harness.puts() = requests.filter { it.method == HttpMethod.Put }.map { it.bookId() to it.sequence() }

  private fun TestScope.flushSentinel(progress: ReadingProgress) {
    progress.save(SENTINEL, BookPlace(sequence = 0, page = 1, pages = 2))
    runCurrent()
  }

  @Test
  fun signedInAPlaceSavedOfflineIsKeptAcrossARestartAndSentOnceOnline() = runTest {
    unreachable = true
    val h = harness(signedIn = true)
    h.session.restore()
    val file = InMemoryTextFile()
    progress(h, file, backgroundScope).save("b1", BookPlace(sequence = 79, page = 80, pages = 120))
    runCurrent()
    assertEquals(listOf("b1" to 79), h.puts())
    assertTrue(file.read()?.contains("79") == true)

    val server = BookDto(id = "b1", postCount = 120, reading = ReadingDto(currentPage = 12, sequence = 11))
    val h2 = harness(signedIn = true)
    h2.session.restore()
    val later = progress(h2, file, backgroundScope)
    assertEquals(79, later.savedOf(server)?.sequence)
    runCurrent()
    assertEquals(listOf("b1" to 79), h2.puts())

    unreachable = false
    h2.connectivity.requestRetry()
    runCurrent()
    assertEquals(listOf("b1" to 79, "b1" to 79), h2.puts())
    assertTrue(file.read()?.contains("79") != true)

    h2.connectivity.requestRetry()
    runCurrent()
    flushSentinel(later)
    assertEquals(listOf("b1" to 79, "b1" to 79, SENTINEL to 0), h2.puts(), "a sent place isn't sent again")
    assertNull(file.read())

    val h3 = harness(signedIn = true)
    h3.session.restore()
    val afterRestart = progress(h3, file, backgroundScope)
    runCurrent()
    flushSentinel(afterRestart)
    assertEquals(listOf(SENTINEL to 0), h3.puts())
  }

  @Test
  fun anotherAccountsUnsentPlaceIsNeitherShownNorSentAtLaunch() = runTest {
    val file = InMemoryTextFile("""{ "version": 1, "unsent": [{ "i": "b1", "s": 4, "p": 5, "n": 10, "a": "someone-else" }] }""")
    val h = harness(signedIn = true)
    h.session.restore()
    val progress = progress(h, file, backgroundScope)
    runCurrent()
    assertNull(progress.savedOf(BookDto(id = "b1")))
    assertNull(file.read())
    flushSentinel(progress)
    assertEquals(listOf(SENTINEL to 0), h.puts(), "sent for another account: ${h.puts()}")
    assertNull(file.read())
  }

  @Test
  fun aPlaceSentAtOnceIsNotKeptAsUnsent() = runTest {
    val h = harness(signedIn = true)
    h.session.restore()
    val file = DeleteCounting(InMemoryTextFile())
    progress(h, file, backgroundScope).save("b1", BookPlace(sequence = 7, page = 8, pages = 20))
    runCurrent()
    assertEquals(listOf("b1" to 7), h.puts())
    assertTrue(file.deletes > 0)

    val h2 = harness(signedIn = true)
    h2.session.restore()
    val later = progress(h2, file, backgroundScope)
    runCurrent()
    assertNull(later.savedOf(BookDto(id = "b1", postCount = 20)))
    flushSentinel(later)
    assertEquals(listOf(SENTINEL to 0), h2.puts(), "sent again: ${h2.puts()}")
  }

  @Test
  fun anUnsentPlaceIsNotSentForAnotherAccount() = runTest {
    unreachable = true
    val h = harness(signedIn = true)
    h.session.restore()
    val file = InMemoryTextFile()
    val progress = progress(h, file, backgroundScope)
    progress.save("b1", BookPlace(sequence = 4, page = 5, pages = 10))
    runCurrent()
    assertEquals(listOf("b1" to 4), h.puts())

    h.session.signOut()
    runCurrent()
    assertNull(progress.savedOf(BookDto(id = "b1"), signedIn = true))
    assertTrue(file.read()?.contains("\"s\":4") != true)

    unreachable = false
    h.connectivity.requestRetry()
    runCurrent()
    assertEquals(listOf("b1" to 4), h.puts())
    h.store.save(storedTokens().copy(user = UserSummary(id = "99", name = "other", avatarUrl = null)))
    h.session.restore()
    h.connectivity.requestRetry()
    runCurrent()
    flushSentinel(progress)
    assertEquals(listOf("b1" to 4, SENTINEL to 0), h.puts())
  }

  @Test
  fun signedInASaveIsSentOnceAndShownAtOnce() = runTest {
    val h = harness(signedIn = true)
    h.session.restore()
    val file = InMemoryTextFile()
    val progress = progress(h, file, backgroundScope)
    val book = BookDto(id = "b1", postCount = 30)

    progress.save("b1", BookPlace(sequence = 11, page = 12, pages = 28))
    runCurrent()

    val sent = h.requests.toList()
    assertEquals(1, sent.size)
    assertEquals(HttpMethod.Put, sent.single().method)
    assertEquals("/pools/b1/reading", sent.single().url.encodedPath)
    assertEquals(11, sent.single().sequence())
    assertEquals(SavedReading(sequence = 11, page = 12, pages = 28, finished = false), progress.savedOf(book.copy(reading = ReadingDto(currentPage = 3, sequence = 2))))
    assertNull(progress.savedOf(book, signedIn = false))
  }

  @Test
  fun landedCountsOnlyThePlacesSankakuTook() = runTest {
    answers += HttpStatusCode.InternalServerError
    val h = harness(signedIn = true)
    h.session.restore()
    val progress = progress(h, InMemoryTextFile(), backgroundScope)
    progress.save("b1", BookPlace(4, 5, 10))
    runCurrent()
    assertEquals(listOf("b1" to 4), h.puts())
    assertEquals(0, progress.landed.value)

    progress.save("b2", BookPlace(1, 2, 10))
    runCurrent()
    assertEquals(listOf("b1" to 4, "b2" to 1), h.puts())
    assertEquals(1, progress.landed.value)

    unreachable = true
    progress.save("b3", BookPlace(1, 2, 10))
    runCurrent()
    assertEquals(listOf("b1" to 4, "b2" to 1, "b3" to 1), h.puts())
    assertEquals(1, progress.landed.value)
  }

  @Test
  fun sendsGoOutInTheOrderSaved() = runTest {
    val h = harness(signedIn = true)
    h.session.restore()
    val progress = progress(h, InMemoryTextFile(), backgroundScope)
    (1..5).forEach { progress.save("b$it", BookPlace(it, it + 1, 10)) }
    runCurrent()
    assertEquals((1..5).map { "b$it" to it }, h.puts())
  }

  @Test
  fun aFailedSendIsNeverSentAgain() = runTest {
    answers += HttpStatusCode.InternalServerError
    val h = harness(signedIn = true)
    h.session.restore()
    val progress = progress(h, InMemoryTextFile(), backgroundScope)
    progress.save("b1", BookPlace(4, 5, 10))
    runCurrent()
    assertEquals(listOf("b1" to 4), h.puts())
    assertEquals(4, progress.savedOf(BookDto(id = "b1"))?.sequence)

    progress.save("b2", BookPlace(1, 2, 10))
    runCurrent()
    assertEquals(listOf("b1" to 4, "b2" to 1), h.puts())
  }

  @Test
  fun aSaveQueuedBeforeASignOutIsNotSentAfterIt() = runTest {
    val h = harness(signedIn = true)
    h.session.restore()
    val progress = progress(h, InMemoryTextFile(), backgroundScope)
    gate = CompletableDeferred()
    progress.save("b1", BookPlace(1, 2, 10))
    runCurrent()
    assertTrue(held)
    progress.save("b2", BookPlace(2, 3, 10))
    progress.save("b3", BookPlace(3, 4, 10))
    h.session.signOut()
    runCurrent()
    gate!!.complete(Unit)
    gate = null
    runCurrent()
    assertEquals(1, progress.landed.value)

    h.store.save(storedTokens())
    h.session.restore()
    runCurrent()
    flushSentinel(progress)
    assertEquals(listOf("b1" to 1, SENTINEL to 0), h.puts())
  }

  @Test
  fun signedOutItStaysOnTheDeviceAndClearEverythingClearsIt() = runTest {
    val h = harness(signedIn = false)
    h.session.restore()
    val file = InMemoryTextFile()
    val progress = progress(h, file, backgroundScope)
    val revision = progress.revision.value

    progress.save("b1", BookPlace(sequence = 5, page = 6, pages = 6))
    runCurrent()

    assertNotNull(file.read())
    assertTrue(h.requests.isEmpty(), "nothing is sent")
    assertTrue(progress.revision.value > revision)
    val book = BookDto(id = "b1", postCount = 6)
    assertEquals(SavedReading(5, 6, 6, finished = true), progress.savedOf(book))
    assertEquals(SavedReading(5, 6, 6, finished = true), progress(h, file, backgroundScope).savedOf(book))

    progress.clear()
    assertNull(progress.savedOf(book))
    assertNull(file.read())
    assertNull(progress(h, file, backgroundScope).savedOf(book))
  }

  @Test
  fun signedInTheServersPlaceIsReadFromTheBook() = runTest {
    val h = harness(signedIn = true)
    h.session.restore()
    val progress = progress(h, InMemoryTextFile(), backgroundScope)
    assertNull(progress.savedOf(BookDto(id = "b1", postCount = 34)))
    val started = progress.savedOf(BookDto(id = "b1", postCount = 34, reading = ReadingDto(currentPage = 12, sequence = 11)))
    assertEquals(SavedReading(11, 12, 34, finished = false), started)
    assertEquals(12f / 34, started!!.fraction)
    assertTrue(progress.savedOf(BookDto(id = "b1", postCount = 34, reading = ReadingDto(currentPage = 34, sequence = 33)))!!.finished)
    assertTrue(progress.savedOf(BookDto(id = "b1", postCount = 34, reading = ReadingDto(currentPage = 34, sequence = 33, percent = 100.0)))!!.finished)
    assertNull(progress.savedOf(BookDto(id = "b1", postCount = 34, reading = ReadingDto(currentPage = 12)), signedIn = false))
  }

  @Test
  fun aShortBookFinishedHereStaysReadAfterARestartWhileTheServerHasThatPage() = runTest {
    val h = harness(signedIn = true)
    h.session.restore()
    val file = InMemoryTextFile()
    progress(h, file, backgroundScope).save("b1", BookPlace(sequence = 19, page = 20, pages = 20))
    runCurrent()
    assertTrue(file.read()?.let { "\"unsent\"" !in it } == true)

    val later = progress(h, file, backgroundScope)
    val atThatPage = BookDto(id = "b1", postCount = 34, reading = ReadingDto(currentPage = 20, sequence = 19, percent = 59.0))
    assertTrue(later.savedOf(atThatPage)!!.finished)
    assertFalse(later.savedOf(atThatPage.copy(reading = ReadingDto(currentPage = 3, sequence = 2)))!!.finished)
  }

  @Test
  fun signingOutForgetsWhatThisAccountSavedHere() = runTest {
    val h = harness(signedIn = true)
    h.session.restore()
    val progress = progress(h, InMemoryTextFile(), backgroundScope)
    progress.save("b1", BookPlace(9, 10, 10))
    runCurrent()
    assertEquals(listOf("b1" to 9), h.puts())
    val book = BookDto(id = "b1", postCount = 34, reading = ReadingDto(currentPage = 10, sequence = 9))
    assertTrue(progress.savedOf(book)!!.finished)
    h.session.signOut()
    runCurrent()
    assertNull(progress.savedOf(BookDto(id = "b1"), signedIn = true))
    assertFalse(progress.savedOf(book, signedIn = true)!!.finished)
    assertNull(progress.savedOf(book, signedIn = false))
  }

  private companion object {
    const val SENTINEL = "sentinel"
  }
}
