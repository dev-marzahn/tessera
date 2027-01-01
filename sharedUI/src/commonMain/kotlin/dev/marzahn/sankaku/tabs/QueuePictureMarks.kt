package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.compose.asPainter
import coil3.memory.MemoryCache
import com.google.fonts.icons.visibility_off
import dev.marzahn.sankaku.data.Variant
import dev.marzahn.sankaku.images.PostImage

@Composable
internal fun rememberMemoryPicture(md5: String): Painter? {
  val context = LocalPlatformContext.current
  return remember(md5) {
    SingletonImageLoader.get(context).memoryCache
      ?.get(MemoryCache.Key(PostImage.cacheKey(md5, Variant.Preview)))
      ?.image
      ?.asPainter(context)
  }
}

@Composable
internal fun BlurredMark() {
  CircleBadge(visibility_off, "Blurred", MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f), Color.White)
}

@Composable
internal fun CircleBadge(
  icon: ImageVector,
  contentDescription: String?,
  ground: Color,
  tint: Color,
  modifier: Modifier = Modifier,
) {
  Box(modifier.size(20.dp).background(ground, CircleShape), Alignment.Center) {
    Icon(icon, contentDescription, Modifier.size(14.dp), tint)
  }
}

internal val BLUR = 10.dp

internal const val BLURRED_TAG = "blurred"

internal const val SEEN_ALPHA = 0.6f
