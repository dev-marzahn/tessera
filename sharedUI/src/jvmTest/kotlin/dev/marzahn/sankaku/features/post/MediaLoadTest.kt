package dev.marzahn.sankaku.features.post

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.asImage
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageResult
import coil3.request.SuccessResult
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.data.Variant
import dev.marzahn.sankaku.images.PostImage
import dev.marzahn.sankaku.net.ConnectivityState
import dev.marzahn.sankaku.ui.Messages
import dev.marzahn.sankaku.ui.components.LoadBarDescription
import kotlinx.coroutines.CompletableDeferred
import kotlinx.io.IOException
import org.jetbrains.skia.Bitmap
import org.junit.jupiter.api.Tag
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import dev.marzahn.sankaku.testing.OFF_THREAD_WAIT_TIMEOUT_MS
import dev.marzahn.sankaku.testing.awaitUntil

@OptIn(ExperimentalTestApi::class, DelicateCoilApi::class)
@Tag("heavy")
@Tag("viewer")
class MediaLoadTest {
  private class Gate : Interceptor {
    val failing = mutableSetOf<Variant>()
    val hanging = mutableSetOf<Variant>()
    val calls = mutableListOf<Variant>()

    @Volatile
    private var hang = CompletableDeferred<Unit>()

    fun failTheHanging(variant: Variant) {
      failing += variant
      val waiting = hang
      hang = CompletableDeferred()
      waiting.complete(Unit)
    }

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
      val variant = (chain.request.data as PostImage).variant
      val hangAtCall = hang
      calls += variant
      if (variant in hanging) hangAtCall.await()
      if (variant in failing) return ErrorResult(null, chain.request, IOException("unreachable"))
      val (w, h) = if (variant == Variant.Sample) SAMPLE_WIDTH to SAMPLE_HEIGHT else 1 to 1
      val bitmap = Bitmap().apply { allocN32Pixels(w, h) }
      return SuccessResult(bitmap.asImage(), chain.request)
    }
  }

  private val gate = Gate()
  private val connectivity = ConnectivityState()

  private val still = PostDto(
    id = "1", md5 = "abc", rating = "g", status = "active", fileType = "image/jpeg",
    previewUrl = "https://s.example.test/p.avif?e=9999999999", sampleUrl = "https://s.example.test/s.jpg?e=9999999999",
    fileUrl = "https://s.example.test/f.jpg?e=9999999999", fileWidth = 400, fileHeight = 300,
  )
  private val gif = still.copy(id = "2", md5 = "def", fileType = "image/gif", fileExt = "gif")

  private val large = still.copy(
    id = "3", md5 = "ghi", fileWidth = SAMPLE_WIDTH * 10, fileHeight = SAMPLE_HEIGHT * 10,
    sampleWidth = SAMPLE_WIDTH, sampleHeight = SAMPLE_HEIGHT,
  )

  private fun ComposeUiTest.zoomPastTheSample(showSample: () -> Boolean = { true }) {
    setContent { PostImageView(large, Modifier.size(400.dp, 300.dp), showSample = showSample()) }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { Variant.Sample in gate.calls }
    waitForIdle()
    onRoot().performTouchInput { doubleClick(center) }
    waitForIdle()
  }

  private fun ComposeUiTest.shows(description: String) =
    onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()

  @Test
  fun aFullFileThatFailsShowsRetryWhichFetchesOnlyItAgain() = runComposeUiTest {
    gate.failing += Variant.File
    zoomPastTheSample()
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { gate.calls.count { it == Variant.File } == 1 }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { shows("Retry loading the image") }
    val samples = gate.calls.count { it == Variant.Sample }

    gate.failing.clear()
    onNodeWithContentDescription("Retry loading the image").performClick()
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { gate.calls.count { it == Variant.File } == 2 }
    assertEquals(samples, gate.calls.count { it == Variant.Sample })
  }

  @Test
  fun aFullFileThatFailedOfflineLoadsAgainWhenTheConnectionComesBack() = runComposeUiTest {
    gate.failing += Variant.File
    zoomPastTheSample()
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { shows("Retry loading the image") }

    gate.failing.clear()
    connectivity.requestRetry()
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { gate.calls.count { it == Variant.File } == 2 }
  }

  @Test
  fun aFullFileStillLoadingShowsTheLoadBarAfterHalfASecond() = runComposeUiTest {
    gate.hanging += Variant.File
    zoomPastTheSample()
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { Variant.File in gate.calls }
    onNodeWithContentDescription(LoadBarDescription).assertDoesNotExist()

    mainClock.advanceTimeBy(700)
    onNodeWithContentDescription(LoadBarDescription).assertExists()
  }

  @BeforeTest
  fun startFixture() {
    val loader = ImageLoader.Builder(PlatformContext.INSTANCE).components { add(gate) }.build()
    SingletonImageLoader.setUnsafe(loader)
    startKoin {
      modules(
        module {
          single { loader }
          single { connectivity }
          single { Messages() }
        },
      )
    }
  }

  @AfterTest
  fun stopFixture() {
    SingletonImageLoader.reset()
    stopKoin()
  }

  @Test
  fun aGifWhoseSampleFailsShowsRetryAndRetryLoadsItAgain() = runComposeUiTest {
    gate.failing += Variant.Sample
    setContent { PostImageView(gif, Modifier.size(400.dp, 300.dp)) }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { gate.calls.count { it == Variant.Sample } == 1 }

    onNodeWithContentDescription("Retry loading the image").assertExists()
    gate.failing.clear()
    onNodeWithContentDescription("Retry loading the image").performClick()
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { gate.calls.count { it == Variant.Sample } == 2 }
  }

  @Test
  fun aGifThatFailedOfflineLoadsAgainWhenTheConnectionComesBack() = runComposeUiTest {
    gate.failing += Variant.Sample
    setContent { PostImageView(gif, Modifier.size(400.dp, 300.dp)) }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { shows("Retry loading the image") }

    gate.failing.clear()
    connectivity.requestRetry()
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { gate.calls.count { it == Variant.Sample } == 2 }
  }

  @Test
  fun aSampleStillLoadingShowsTheLoadBarOnlyAfterHalfASecond() = runComposeUiTest {
    gate.hanging += Variant.Sample
    mainClock.autoAdvance = false
    setContent { PostImageView(still, Modifier.size(400.dp, 300.dp)) }
    mainClock.advanceTimeBy(300)

    onNodeWithContentDescription(LoadBarDescription).assertDoesNotExist()
    mainClock.advanceTimeBy(400)
    onNodeWithContentDescription(LoadBarDescription).assertExists()
  }

  @Test
  fun aSampleTakenOutAndBroughtBackIsLoadingAgain() = runComposeUiTest {
    var showSample by mutableStateOf(true)
    var loaded = false
    setContent {
      PostImageView(still, Modifier.size(400.dp, 300.dp), showSample = showSample, onShown = { loaded = true })
    }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { loaded }

    showSample = false
    waitForIdle()
    gate.hanging += Variant.Sample
    showSample = true
    mainClock.advanceTimeBy(700)

    onNodeWithContentDescription(LoadBarDescription).assertExists()
  }

  @Test
  fun aGifStillLoadingShowsTheLoadBarToo() = runComposeUiTest {
    gate.hanging += Variant.Sample
    mainClock.autoAdvance = false
    setContent { PostImageView(gif, Modifier.size(400.dp, 300.dp)) }
    mainClock.advanceTimeBy(700)

    onNodeWithContentDescription(LoadBarDescription).assertExists()
  }

  @Test
  fun aSampleThatFailedThenLoadedOffersNoRetryOnceTakenOut() = runComposeUiTest {
    var showSample by mutableStateOf(true)
    var loaded = false
    gate.failing += Variant.Sample
    setContent {
      PostImageView(still, Modifier.size(400.dp, 300.dp), showSample = showSample, onShown = { loaded = true })
    }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { shows("Retry loading the image") }

    showSample = false
    waitForIdle()
    gate.failing.clear()
    showSample = true
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { loaded }
    showSample = false
    waitForIdle()

    onNodeWithContentDescription("Retry loading the image").assertDoesNotExist()
  }

  @Test
  fun aFullFileThatFailedOffersNoRetryOnceTheSampleIsTakenOut() = runComposeUiTest {
    var showSample by mutableStateOf(true)
    gate.failing += Variant.File
    zoomPastTheSample { showSample }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { shows("Retry loading the image") }

    showSample = false
    waitForIdle()

    onNodeWithContentDescription("Retry loading the image").assertDoesNotExist()
  }

  @Test
  fun aPreviewThatFailedOfflineLoadsAgainUnderTheLoadedSample() = runComposeUiTest {
    var loaded = false
    gate.failing += Variant.Preview
    setContent { PostImageView(still, Modifier.size(400.dp, 300.dp), onShown = { loaded = true }) }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS, "the sample is loaded") { loaded }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS, "the preview is requested") { Variant.Preview in gate.calls }
    val samples = gate.calls.count { it == Variant.Sample }

    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS, "the preview is requested again after a retry") {
      connectivity.requestRetry()
      gate.calls.count { it == Variant.Preview } >= 2
    }
    waitForIdle()

    assertEquals(samples, gate.calls.count { it == Variant.Sample })
  }

  @Test
  fun aLoadedSampleShowsNoLoadBar() = runComposeUiTest {
    setContent { PostImageView(still, Modifier.size(400.dp, 300.dp)) }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { Variant.Sample in gate.calls }
    mainClock.advanceTimeBy(1_000)

    onNodeWithContentDescription(LoadBarDescription).assertDoesNotExist()
    assertEquals(0, gate.calls.count { it == Variant.File })
  }

  @Test
  fun retryingInTheFrameTheLoadBarLeavesTakesTheChipAwayAndBringsTheBarBack() = runComposeUiTest {
    gate.hanging += Variant.Sample
    mainClock.autoAdvance = false
    setContent { PostImageView(gif, Modifier.size(400.dp, 300.dp)) }
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) { Variant.Sample in gate.calls }
    mainClock.advanceTimeBy(700)
    gate.failTheHanging(Variant.Sample)
    awaitUntil(OFF_THREAD_WAIT_TIMEOUT_MS) {
      mainClock.advanceTimeByFrame()
      shows("Retry loading the image")
    }
    onNodeWithContentDescription(LoadBarDescription).assertExists()

    onNodeWithContentDescription("Retry loading the image").performClick()
    mainClock.advanceTimeByFrame()
    onNodeWithContentDescription("Retry loading the image").assertDoesNotExist()
    onNodeWithContentDescription(LoadBarDescription).assertDoesNotExist()

    mainClock.advanceTimeBy(700)
    onNodeWithContentDescription("Retry loading the image").assertDoesNotExist()
    onNodeWithContentDescription(LoadBarDescription).assertExists()
  }

  private companion object {
    const val SAMPLE_WIDTH = 400
    const val SAMPLE_HEIGHT = 300
  }
}
