package dev.marzahn.sankaku.features.grid

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState

private const val SHEET_FLING = 1200f

internal class ViewerMovement(val dismiss: CardDismiss, val sheet: ViewerSheetState, val closing: Boolean)

@Composable
internal fun rememberViewerMovement(
  card: ViewerCard,
  opening: ViewerOpening,
  postId: String?,
  spec: AnimationSpec<Float>,
  isGoing: () -> Boolean,
): ViewerMovement {
  val scope = rememberCoroutineScope()
  val currentIsGoing by rememberUpdatedState(isGoing)
  val isClosing: () -> Boolean = remember(card) { { card.leaving || currentIsGoing() } }
  val closing = isClosing()
  val dismiss = rememberCardDismiss(opening, spec, isClosing)
  val sheet = key(opening) { rememberViewerSheetState(scope, spec, SHEET_FLING, isClosing, postId) }
  LaunchedEffect(dismiss, sheet, closing) {
    if (closing) {
      sheet.closeStarted()
      dismiss.closeStarted()
    }
  }
  return ViewerMovement(dismiss, sheet, closing)
}
