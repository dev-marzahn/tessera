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

@OptIn(ExperimentalCoroutinesApi::class)
class ReadingProgressTest {
  private fun TestScope.harness(
    signedIn: Boolean,
    onPut: suspend () -> HttpStatusCode = { HttpStatusCode.OK },
  ) = Harness(
    store = InMemoryTokenStore(if (signedIn) storedTokens() else null),
    dispatcher = StandardTestDispatcher(testScheduler),
  ) { request ->
    val status = if (request.method == HttpMethod.Put) onPut() else HttpStatusCode.OK
    json("""{ "success": ${status == HttpStatusCode.OK} }""", status)
  }

  private fun HttpRequestData.sequence() =
    Json.parseToJsonElement((body as TextContent).text).jsonObject["sequence"]!!.jsonPrimitive.content.toInt()

  private fun HttpRequestData.bookId() = url.encodedPath.removePrefix("/pools/").removeSuffix("/reading")

  private fun progress(
    h: Harness,
    file: TextFile,
    scope: CoroutineScope,
    broken: TextFile = InMemoryTextFile(),
  ) = ReadingProgress(BooksApi(h.mainClient), h.session, h.connectivity, file, scope, broken)

  private fun Harness.puts() = requests.filter { it.method == HttpMethod.Put }.map { it.bookId() to it.sequence() }

  private fun TestScope.flushSentinel(progress: ReadingProgress) {
    progress.save(SENTINEL, BookPlace(sequence = 0, page = 1, pages = 2))
    runCurrent()
  }

  @Test
  fun signedInAPlaceSavedOfflineIsKeptAcrossARestartAndSentOnceOnline() = runTest {
    var unreachable = true
    val onPut: suspend () -> HttpStatusCode = {
      if (unreachable) throw IOException("unreachable")
      HttpStatusCode.OK
    }
    val h = harness(signedIn = true, onPut = onPut)
    h.session.restore()
    val file = InMemoryTextFile()
    progress(h, file, backgroundScope).save("b1", BookPlace(sequence = 79, page = 80, pages = 120))
    runCurrent()
    assertEquals(listOf("b1" to 79), h.puts())
    assertTrue(file.read()?.contains("79") == true)

    val server = BookDto(id = "b1", postCount = 120, reading = ReadingDto(currentPage = 12, sequence = 11))
    val h2 = harness(signedIn = true, onPut = onPut)
    h2.session.restore()
    val later = progress(h2, file, backgroundScope)
    assertEquals(79, later.savedOf(server)?.sequence)
    runCurrent()
    assertEquals(listOf("b1" to 79), h2.puts())
    assertTrue(h2.connectivity.offline.value)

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

    val h3 = harness(signedIn = true, onPut = onPut)
    h3.session.restore()
    val afterRestart = progress(h3, file, backgroundScope)
    runCurrent()
    flushSentinel(afterRestart)
    assertEquals(listOf(SENTINEL to 0), h3.puts())
  }

  @Test
  fun anotherAccountsUnsentPlaceIsNeitherShownNorSentAtLaunch() = runTest {
    val file = InMemoryTextFile(
      """{ "version": 1, "unsent": [{ "i": "b1", "s": 4, "p": 5, "n": 10, "a": "someone-else" }] }""",
    )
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
  fun anUnsentPlaceIsNotSentForAnotherAccount() = runTest {
    var unreachable = true
    val h = harness(signedIn = true) {
      if (unreachable) throw IOException("unreachable")
      HttpStatusCode.OK
    }
    h.session.restore()
    val file = InMemoryTextFile()
    val progress = progress(h, file, backgroundScope)
    progress.save("b1", BookPlace(sequence = 4, page = 5, pages = 10))
    runCurrent()
    assertEquals(listOf("b1" to 4), h.puts())
    assertNotNull(file.read())

    h.session.signOut()
    runCurrent()
    assertNull(progress.savedOf(BookDto(id = "b1"), signedIn = true))
    assertNull(file.read())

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
  fun landedCountsOnlyThePlacesSankakuTook() = runTest {
    val answers = ArrayDeque(listOf(HttpStatusCode.InternalServerError, HttpStatusCode.OK))
    var unreachable = false
    val h = harness(signedIn = true) {
      if (unreachable) throw IOException("unreachable")
      answers.removeFirstOrNull() ?: HttpStatusCode.OK
    }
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
    assertTrue(h.connectivity.offline.value)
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
  fun aSaveQueuedBeforeASignOutIsNotSentAfterIt() = runTest {
    val entered = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
    val h = harness(signedIn = true) {
      entered.complete(Unit)
      release.await()
      HttpStatusCode.OK
    }
    h.session.restore()
    val progress = progress(h, InMemoryTextFile(), backgroundScope)
    progress.save("b1", BookPlace(1, 2, 10))
    entered.await()
    progress.save("b2", BookPlace(2, 3, 10))
    progress.save("b3", BookPlace(3, 4, 10))
    h.session.signOut()
    runCurrent()
    release.complete(Unit)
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
    val started = progress.savedOf(
      BookDto(id = "b1", postCount = 34, reading = ReadingDto(currentPage = 12, sequence = 11)),
    )
    assertEquals(SavedReading(11, 12, 34, finished = false), started)
    assertEquals(12f / 34, started!!.fraction)
    assertTrue(
      progress.savedOf(BookDto(id = "b1", postCount = 34, reading = ReadingDto(currentPage = 34, sequence = 33)))!!
        .finished,
    )
    assertTrue(
      progress.savedOf(
        BookDto(id = "b1", postCount = 34, reading = ReadingDto(currentPage = 34, sequence = 33, percent = 100.0)),
      )!!.finished,
    )
    assertNull(
      progress.savedOf(BookDto(id = "b1", postCount = 34, reading = ReadingDto(currentPage = 12)), signedIn = false),
    )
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
    val atThatPage = BookDto(
      id = "b1", postCount = 34, reading = ReadingDto(currentPage = 20, sequence = 19, percent = 59.0),
    )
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

  @Test
  fun damagedReadingsAreKeptBesideTheOnesWithTheNextPlaceUntilTheUserSignsOut() = runTest {
    for (signedIn in listOf(false, true)) {
      val h = harness(signedIn)
      h.session.restore()
      val file = InMemoryTextFile(DAMAGED)
      val broken = InMemoryTextFile()
      val progress = progress(h, file, backgroundScope, broken)
      runCurrent()
      assertEquals(DAMAGED, broken.read())

      progress.save("b1", BookPlace(sequence = 9, page = 10, pages = 10))
      runCurrent()
      assertEquals(DAMAGED, broken.read())
      val book = BookDto(id = "b1", postCount = 34, reading = ReadingDto(currentPage = 10, sequence = 9))
      assertTrue(progress(h, file, backgroundScope).savedOf(book)!!.finished)

      h.store.save(storedTokens())
      h.session.restore()
      runCurrent()
      assertEquals(DAMAGED, broken.read())

      h.session.signOut()
      runCurrent()
      assertNull(broken.read())
    }
  }

  @Test
  fun damagedReadingsAreOverwrittenOnlyOnceTheirCopyIsWritten() = runTest {
    val h = harness(signedIn = false)
    h.session.restore()
    val file = InMemoryTextFile(DAMAGED)
    val broken = FileOnAFullDisk()
    val progress = progress(h, file, backgroundScope, broken)
    runCurrent()

    h.store.save(storedTokens())
    h.session.restore()
    runCurrent()
    assertEquals(DAMAGED, file.read())

    broken.full = false
    progress.save("b1", BookPlace(sequence = 9, page = 10, pages = 10))
    runCurrent()
    assertEquals(DAMAGED, broken.read())
    assertTrue("b1" in file.read().orEmpty())
  }

  private companion object {
    const val SENTINEL = "sentinel"
    const val DAMAGED = """{"version":1,"books":[{"i":"b9","s":4"""
  }
}
