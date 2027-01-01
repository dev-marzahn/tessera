package dev.marzahn.sankaku.tabs

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.fonts.icons.menu_book
import com.google.fonts.icons.play_arrow_filled
import com.google.fonts.icons.schedule
import com.google.fonts.icons.visibility_off
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.PostType
import dev.marzahn.sankaku.features.post.postTypeName
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.shell.LocalQueuePageVisibility
import dev.marzahn.sankaku.shell.aboveSharedTransitions
import dev.marzahn.sankaku.shell.fadesWith
import dev.marzahn.sankaku.shell.rememberArrivals
import dev.marzahn.sankaku.shell.sharedPicture
import dev.marzahn.sankaku.ui.components.MediaBadge

@Composable
internal fun QueueWallTile(
  tile: WallTile,
  blurAdult: Boolean,
  sharing: Boolean,
  actions: WallActions,
  modifier: Modifier,
  onShow: () -> Unit,
) {
  val page = LocalQueuePageVisibility.current
  Box(
    modifier
      .aspectRatio(1f)
      .clip(WALL_PICTURE_SHAPE)
      .wallItem(actions.holdOf(tile, blurAdult), actions, onShow)
      .clearAndSetSemantics { contentDescription = tile.spoken },
  ) {
    TravellingPicture(tile, blurred = blurAdult && tile.adult, page, sharing)
    val abovePicture = if (page != null && sharing && tile.current) {
      Modifier.aboveSharedTransitions().fadesWith(page, shown = 1f, away = 0f)
    } else {
      Modifier
    }
    Box(abovePicture.fillMaxSize()) {
      if (tile.current) HereFrame()
      Marks(tile, inset = 6.dp)
    }
  }
}

@Composable
private fun HereFrame() {
  val primary = MaterialTheme.colorScheme.primary
  val label = MaterialTheme.typography.labelMedium
  Box(Modifier.fillMaxSize().clip(WALL_PICTURE_SHAPE).border(4.dp, primary, WALL_PICTURE_SHAPE)) {
    Text(
      YOURE_HERE,
      Modifier.fillMaxWidth().background(primary).padding(horizontal = 6.dp, vertical = 2.dp),
      color = MaterialTheme.colorScheme.onPrimary,
      autoSize = TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = label.fontSize),
      textAlign = TextAlign.Center,
      maxLines = 1,
      style = label,
    )
  }
}

@Composable
private fun BoxScope.Marks(tile: WallTile, inset: Dp) {
  TypeBadge(tile, Modifier.align(Alignment.BottomStart).padding(inset))
  StateBadge(tile.mark, Modifier.align(Alignment.BottomEnd).padding(inset))
}

@Composable
private fun TravellingPicture(tile: WallTile, blurred: Boolean, page: AnimatedVisibilityScope?, sharing: Boolean) {
  val post = tile.tab.top as? Route.Post
  key(rememberArrivals(page)) {
    val travels = if (post?.md5 == null) {
      Modifier
    } else {
      Modifier.sharedPicture(post.id, page, sharing && !blurred, slow = false, WALL_PICTURE_SHAPE)
    }
    val dims = when {
      tile.mark != WallMark.Seen -> Modifier
      page != null && sharing -> Modifier.fadesWith(page, shown = SEEN_ALPHA, away = 1f)
      else -> Modifier.alpha(SEEN_ALPHA)
    }
    QueueWallPicture(lonePicture(tile.tab.top), blurred, travels.then(dims)) { NameInsteadOfPicture(tile) }
  }
}

@Composable
internal fun WallTileThumb(tile: WallTile, blurAdult: Boolean, size: Dp) {
  WallThumb(tile.tab, lonePicture(tile.tab.top), blurred = blurAdult && tile.adult, Modifier.size(size)) {
    Marks(tile, inset = 3.dp)
  }
}

@Composable
private fun NameInsteadOfPicture(tile: WallTile) {
  val top = if (tile.current) 24.dp else 6.dp
  Column(
    Modifier.padding(start = 6.dp, end = 6.dp, top = top, bottom = 28.dp),
    Arrangement.Center,
    Alignment.CenterHorizontally,
  ) {
    TabIcon(tile.tab.top, decorative = true, picture = false)
    Text(
      tile.tab.title,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
      overflow = TextOverflow.Ellipsis,
      style = MaterialTheme.typography.labelSmall,
    )
  }
}

@Composable
private fun TypeBadge(tile: WallTile, modifier: Modifier) {
  if (tile.tab.kind == QueueKind.KeptBook) return MediaBadge(menu_book, null, "Book", modifier)
  when (val type = tile.type) {
    PostType.Video -> MediaBadge(play_arrow_filled, null, postTypeName(type), modifier)
    PostType.Gif -> MediaBadge(null, "GIF", postTypeName(type), modifier)
    PostType.Flash -> MediaBadge(null, "Flash", postTypeName(type), modifier)
    PostType.Picture, null -> Unit
  }
}

@Composable
private fun StateBadge(mark: WallMark, modifier: Modifier) {
  val colors = MaterialTheme.colorScheme
  when (mark) {
    WallMark.None -> Unit
    WallMark.Later -> CircleBadge(schedule, null, colors.primary, colors.onPrimary, modifier)
    WallMark.Seen -> CircleBadge(visibility_off, null, Color.Black.copy(alpha = 0.6f), Color.White, modifier)
  }
}
