package dev.marzahn.sankaku

import android.content.ComponentCallbacks2
import android.content.res.Configuration

internal class LowMemoryTrim(
  private val onLowMemory: () -> Unit,
) : ComponentCallbacks2 {
  @Suppress("DEPRECATION")
  override fun onTrimMemory(level: Int) {
    if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) onLowMemory()
  }

  override fun onConfigurationChanged(newConfig: Configuration) = Unit

  @Suppress("OVERRIDE_DEPRECATION")
  override fun onLowMemory() = onLowMemory.invoke()
}
