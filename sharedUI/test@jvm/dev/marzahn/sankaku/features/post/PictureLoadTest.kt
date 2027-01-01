package dev.marzahn.sankaku.features.post

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.compose.AsyncImagePainter
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.data.Variant
import dev.marzahn.sankaku.images.PostImage
import dev.marzahn.sankaku.images.imageFailure
import dev.marzahn.sankaku.net.ConnectivityState
import dev.marzahn.sankaku.testing.CompositionWithoutUi
import dev.marzahn.sankaku.testing.runCompositionWithoutUi
import kotlinx.io.IOException
import org.junit.jupiter.api.Tag
import kotlin.test.Test
import kotlin.test.assertEquals

@Tag("viewer")
class PictureLoadTest {
  private val connectivity = ConnectivityState()
  private val errors = mutableMapOf<Variant, Throwable>()
  private val loads = mutableListOf<Variant>()
  private lateinit var picture: PictureLoad

  private val eachOnce = Variant.entries.associateWith { 1 }
  private val loadCounts get() = loads.groupingBy { it }.eachCount()

  private fun errorOf(variant: Variant): Throwable? {
    loads += variant
    return errors[variant]
  }

  private fun painterError(error: Throwable): AsyncImagePainter.State {
    val request = ImageRequest.Builder(PlatformContext.INSTANCE).build()
    return AsyncImagePainter.State.Error(null, ErrorResult(null, request, error))
  }

  private fun CompositionWithoutUi.showZoomedPicture() = setContent {
    val load = rememberPictureLoad("1", showSample = true, connectivity)
    picture = load
    LaunchedEffect(load.previewAttempt) { errorOf(Variant.Preview)?.let { load.preview.follow(painterError(it)) } }
    key(load.sampleAttempt) {
      LaunchedEffect(Unit) {
        val error = errorOf(Variant.Sample)
        if (error == null) load.sample.loaded = true else load.sample.failure = imageFailure(error)
      }
      if (load.sample.loaded) {
        LaunchedEffect(load.sample.fullAttempt) {
          errorOf(Variant.File)?.let { load.sample.fullFailure = imageFailure(it) }
        }
      }
    }
  }

  private fun CompositionWithoutUi.connectionComesBack() = change {
    errors.clear()
    connectivity.requestRetry()
  }

  private fun onlyLoadsAgainOnceWhenBack(variant: Variant) = runCompositionWithoutUi {
    errors[variant] = IOException("offline")
    showZoomedPicture()

    repeat(2) { connectionComesBack() }

    assertEquals(eachOnce + (variant to 2), loadCounts)
  }

  private fun onlyLoadsAgainOnRetry(variant: Variant, retry: () -> Unit) = runCompositionWithoutUi {
    errors[variant] = IllegalStateException("not a picture")
    showZoomedPicture()
    val loadsBefore = loads.toList()

    connectionComesBack()
    assertEquals(loadsBefore, loads)

    change(retry)
    assertEquals(eachOnce + (variant to 2), loadCounts)
  }

  @Test
  fun aPreviewThatFailedOfflineLoadsAgainOnceWhenTheConnectionIsBack() = onlyLoadsAgainOnceWhenBack(Variant.Preview)

  @Test
  fun aSampleThatFailedOfflineLoadsAgainOnceWhenTheConnectionIsBack() = onlyLoadsAgainOnceWhenBack(Variant.Sample)

  @Test
  fun aFullFileThatFailedOfflineLoadsAgainOnceWithoutTheSample() = onlyLoadsAgainOnceWhenBack(Variant.File)

  @Test
  fun aPreviewThatFailedForAnotherReasonWaitsForRetry() =
    onlyLoadsAgainOnRetry(Variant.Preview) { picture.retry() }

  @Test
  fun aSampleThatFailedForAnotherReasonWaitsForRetry() =
    onlyLoadsAgainOnRetry(Variant.Sample) { picture.retry() }

  @Test
  fun aFullFileThatFailedForAnotherReasonWaitsForRetryAndLeavesTheSample() =
    onlyLoadsAgainOnRetry(Variant.File) { picture.sample.retryFull() }

  @Test
  fun theFullFileLoadsOnlyOnceZoomedPastTheSample() = runCompositionWithoutUi {
    val loader = ImageLoader.Builder(PlatformContext.INSTANCE).components {
      add(
        Interceptor { chain ->
          loads += (chain.request.data as PostImage).variant
          ErrorResult(null, chain.request, IOException("no picture"))
        },
      )
    }.build()
    val post = PostDto(
      id = "1",
      md5 = "abc",
      rating = "g",
      status = "active",
      sampleUrl = "https://s.example.test/s.jpg",
      fileUrl = "https://s.example.test/f.jpg",
      sampleWidth = 400,
      fileWidth = 4000,
    )
    var shownWidth by mutableFloatStateOf(0f)
    setContent {
      LaunchedEffect(Unit) {
        loadFullOncePastSample(post, { shownWidth }, loader, PlatformContext.INSTANCE, onLoading = {})
      }
    }

    change { shownWidth = 400f }
    assertEquals(emptyList(), loads)

    change { shownWidth = 401f }
    assertEquals(listOf(Variant.File), loads)
  }
}
