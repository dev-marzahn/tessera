package dev.marzahn.sankaku.testing

import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard

internal class FakeClipboard : Clipboard {
  var entry: ClipEntry? = null
    private set

  override suspend fun getClipEntry(): ClipEntry? = entry

  override suspend fun setClipEntry(clipEntry: ClipEntry?) {
    entry = clipEntry
  }
}
