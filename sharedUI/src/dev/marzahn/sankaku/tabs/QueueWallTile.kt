package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.fonts.icons.menu_book
import com.google.fonts.icons.play_arrow_filled
import com.google.fonts.icons.schedule
import com.google.fonts.icons.visibility_off
import dev.marzahn.sankaku.data.PostType
import dev.marzahn.sankaku.features.post.postTypeName
import dev.marzahn.sankaku.queue.QueueKind
import dev.marzahn.sankaku.ui.components.MediaBadge

@Composable
internal fun QueueWallTile(tile: WallTile, blurAdult: Boolean, onShow: (TabState) -> Unit) {
  val primary = MaterialTheme.colorScheme.primary
  Box(
    Modifier
      .aspectRatio(1f)
      .clip(WALL_PICTURE_SHAPE)
      .clickable(onClickLabel = "Show") { onShow(tile.tab) }
      .clearAndSetSemantics { contentDescription = tile.spoken }
      .then(if (tile.current) Modifier.border(4.dp, primary, WALL_PICTURE_SHAPE) else Modifier),
  ) {
    QueueWallPicture(
      lonePicture(tile.tab.top),
      blurred = blurAdult && tile.adult,
      Modifier.alpha(if (tile.mark == WallMark.Seen) SEEN_ALPHA else 1f),
    ) { NameInsteadOfPicture(tile) }
    if (tile.current) {
      val label = MaterialTheme.typography.labelMedium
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
    TypeBadge(tile, Modifier.align(Alignment.BottomStart).padding(MARK_INSET))
    StateBadge(tile.mark, Modifier.align(Alignment.BottomEnd).padding(MARK_INSET))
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

private val MARK_INSET = 6.dp
