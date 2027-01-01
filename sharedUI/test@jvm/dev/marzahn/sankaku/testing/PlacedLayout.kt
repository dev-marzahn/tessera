package dev.marzahn.sankaku.testing

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.IntSize

internal object PlacedLayout : LayoutCoordinates {
  override val size = IntSize.Zero
  override val providedAlignmentLines = emptySet<AlignmentLine>()
  override val parentLayoutCoordinates = null
  override val parentCoordinates = null
  override val isAttached = true
  override fun windowToLocal(relativeToWindow: Offset) = relativeToWindow
  override fun localToWindow(relativeToLocal: Offset) = relativeToLocal
  override fun localToRoot(relativeToLocal: Offset) = relativeToLocal
  override fun localPositionOf(sourceCoordinates: LayoutCoordinates, relativeToSource: Offset) = relativeToSource
  override fun localBoundingBoxOf(sourceCoordinates: LayoutCoordinates, clipBounds: Boolean) = Rect.Zero
  override fun get(alignmentLine: AlignmentLine) = AlignmentLine.Unspecified
}
