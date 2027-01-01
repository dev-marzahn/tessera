package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil3.SingletonImageLoader
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import dev.marzahn.sankaku.images.PostImage
import dev.marzahn.sankaku.images.cachedPostImageRequest

@Composable
internal fun QueueWallPicture(
  image: PostImage?,
  blurred: Boolean,
  modifier: Modifier = Modifier,
  notOnDevice: @Composable () -> Unit,
) {
  Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) {
    val picture = image?.let { rememberMemoryPicture(it.md5) ?: rememberDiskPicture(it) }
    if (picture == null) {
      notOnDevice()
    } else {
      val blur = if (blurred) Modifier.testTag(BLURRED_TAG).blur(BLUR) else Modifier
      Image(picture, contentDescription = null, blur.fillMaxSize(), contentScale = ContentScale.Crop)
      if (blurred) BlurredMark()
    }
  }
}

@Composable
internal fun WallThumb(
  of: TabState,
  image: PostImage?,
  blurred: Boolean,
  modifier: Modifier,
  marks: @Composable BoxScope.() -> Unit = {},
) {
  Box(modifier.clip(WALL_PICTURE_SHAPE)) {
    QueueWallPicture(image, blurred) { TabIcon(of.top, size = 24.dp, decorative = true, picture = false) }
    marks()
  }
}

@Composable
internal fun PictureAndWords(
  modifier: Modifier,
  picture: @Composable () -> Unit,
  words: @Composable ColumnScope.() -> Unit,
) {
  Row(modifier, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    picture()
    Column(verticalArrangement = Arrangement.spacedBy(2.dp), content = words)
  }
}

@Composable
private fun rememberDiskPicture(image: PostImage): Painter? {
  val painter = rememberAsyncImagePainter(cachedPostImageRequest(LocalPlatformContext.current, image))
  val state by painter.state.collectAsState()
  return painter.takeUnless { state is AsyncImagePainter.State.Error }
}

@Composable
internal fun PicturesBackInMemory(grid: LazyGridState, blocks: List<WallBlock>) {
  val context = LocalPlatformContext.current
  LifecycleEventEffect(Lifecycle.Event.ON_START) {
    val shown = grid.layoutInfo.visibleItemsInfo.mapTo(HashSet()) { it.key }
    val tiles = blocks.flatMap { it.tiles }.filter { it.key in shown }
    for (image in tiles.mapNotNull { lonePicture(it.tab.top) }) {
      SingletonImageLoader.get(context).enqueue(cachedPostImageRequest(context, image))
    }
  }
}

internal val WALL_PICTURE_SHAPE = RoundedCornerShape(12.dp)
