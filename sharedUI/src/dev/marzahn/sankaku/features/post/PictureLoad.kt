package dev.marzahn.sankaku.features.post

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.compose.AsyncImagePainter
import coil3.request.ImageResult
import dev.marzahn.sankaku.api.dto.PostDto
import dev.marzahn.sankaku.data.Variant
import dev.marzahn.sankaku.images.ImageFailure
import dev.marzahn.sankaku.images.failure
import dev.marzahn.sankaku.net.ConnectivityState
import dev.marzahn.sankaku.shell.RetryWhenBack
import kotlinx.coroutines.flow.first
import org.koin.compose.koinInject

@Stable
internal class PreviewState {
  var shown by mutableStateOf(false)
    private set
  var failure by mutableStateOf<ImageFailure?>(null)
    private set

  fun follow(painter: AsyncImagePainter.State) {
    shown = painter is AsyncImagePainter.State.Success
    failure = painter.failure()
  }
}

@Stable
internal class SampleState {
  var loaded by mutableStateOf(false)
  var failure by mutableStateOf<ImageFailure?>(null)
  var fullLoading by mutableStateOf(false)
  var fullFailure by mutableStateOf<ImageFailure?>(null)
  var fullAttempt by mutableIntStateOf(0)
    private set

  fun retryFull() {
    fullFailure = null
    fullAttempt++
  }
}

internal class PictureLoad(
  val previewAttempt: Int,
  val preview: PreviewState,
  val sampleAttempt: Int,
  val sample: SampleState,
  val retry: () -> Unit,
)

@Composable
internal fun rememberPictureLoad(
  postId: String,
  showSample: Boolean,
  connectivity: ConnectivityState = koinInject(),
): PictureLoad {
  var previewAttempt by remember(postId) { mutableIntStateOf(0) }
  val preview = remember(postId, previewAttempt) { PreviewState() }
  var sampleAttempt by remember(postId) { mutableIntStateOf(0) }
  val sample = remember(postId, sampleAttempt, showSample) { SampleState() }
  RetryWhenBack(connectivity) {
    if (preview.failure == ImageFailure.Unreachable) previewAttempt++
    if (sample.failure == ImageFailure.Unreachable) sampleAttempt++
    if (sample.fullFailure == ImageFailure.Unreachable) sample.retryFull()
  }
  return PictureLoad(
    previewAttempt,
    preview,
    sampleAttempt,
    sample,
    retry = {
      if (preview.failure != null) previewAttempt++
      if (sample.failure != null) sampleAttempt++
    },
  )
}

internal suspend fun loadFullOncePastSample(
  post: PostDto,
  shownWidth: () -> Float,
  imageLoader: ImageLoader,
  context: PlatformContext,
  onLoading: (Boolean) -> Unit,
): ImageResult? {
  val sampleWidth = post.sampleWidth
  val fileIsLarger = sampleWidth != null && sampleWidth < (post.fileWidth ?: 0)
  if (!fileIsLarger || sampleVariant(post) == Variant.File) return null
  snapshotFlow { shownWidth() > sampleWidth }.first { it }
  onLoading(true)
  return try {
    imageLoader.execute(downloadRequest(context, post, Variant.File))
  } finally {
    onLoading(false)
  }
}
