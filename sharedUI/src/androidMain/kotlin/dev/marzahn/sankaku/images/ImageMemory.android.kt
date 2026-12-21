package dev.marzahn.sankaku.images

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.memory.MemoryCache
import coil3.memoryCacheMaxSizePercentWhileInBackground

private const val ANDROID_MEMORY_CACHE_PERCENT = 0.15
private const val EMPTY_STRONG_CACHE_WHILE_HIDDEN = 0.0

internal actual fun ImageLoader.Builder.imageMemoryPolicy(context: PlatformContext): ImageLoader.Builder =
  memoryCache {
    MemoryCache.Builder()
      .maxSizePercent(context, ANDROID_MEMORY_CACHE_PERCENT)
      .build()
      .also { registerLowMemoryTrim(context.applicationContext, it) }
  }
    .memoryCacheMaxSizePercentWhileInBackground(EMPTY_STRONG_CACHE_WHILE_HIDDEN)

private fun registerLowMemoryTrim(application: Context, cache: MemoryCache) {
  application.registerComponentCallbacks(
    object : ComponentCallbacks2 {
      @Suppress("DEPRECATION")
      override fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) cache.clear()
      }

      override fun onConfigurationChanged(newConfig: Configuration) = Unit

      @Suppress("OVERRIDE_DEPRECATION")
      override fun onLowMemory() = Unit
    },
  )
}
