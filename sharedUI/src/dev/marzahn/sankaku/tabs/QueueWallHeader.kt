package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import com.google.fonts.icons.arrow_back
import dev.marzahn.sankaku.shell.MenuBadge

@Composable
internal fun QueueWallHeader(
  count: Int?,
  wayBack: WayBack?,
  blurAdult: Boolean,
  onBack: () -> Unit,
  onMenu: () -> Unit,
  menuBadge: MenuBadge,
) {
  QueueHeader(onMenu, menuBadge, count) {
    if (wayBack != null) WayBackButton(wayBack, blurAdult, onBack)
  }
}

@Composable
private fun WayBackButton(wayBack: WayBack, blurAdult: Boolean, onBack: () -> Unit) {
  val colors = MaterialTheme.colorScheme
  val button = Modifier
    .size(48.dp)
    .clip(WALL_PICTURE_SHAPE)
    .clickable(onClick = onBack)
    .clearAndSetSemantics {
      contentDescription = "Back to ${wayBack.tab.title}"
      role = Role.Button
    }
  Box(button, Alignment.Center) {
    Box(Modifier.size(40.dp).clip(WALL_PICTURE_SHAPE).border(2.dp, colors.primary, WALL_PICTURE_SHAPE)) {
      QueueWallPicture(wayBack.picture, blurred = blurAdult && wayBack.adult) {
        TabIcon(wayBack.tab.top, size = 24.dp, decorative = true, picture = false)
      }
    }
    CircleBadge(arrow_back, null, colors.primary, colors.onPrimary, Modifier.align(Alignment.BottomEnd).rotate(180f))
  }
}
