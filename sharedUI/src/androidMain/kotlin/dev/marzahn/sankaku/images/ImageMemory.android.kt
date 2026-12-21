package dev.marzahn.sankaku.images

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.memory.MemoryCache
import coil3.memoryCacheMaxSizePercentWhileInBackground
import dev.marzahn.sankaku.LowMemoryTrim

private const val ANDROID_MEMORY_CACHE_PERCENT = 0.15
private const val EMPTY_STRONG_CACHE_WHILE_HIDDEN = 0.0

internal actual fun ImageLoader.Builder.imageMemoryPolicy(context: PlatformContext): ImageLoader.Builder =
  memoryCache {
    MemoryCache.Builder()
      .maxSizePercent(context, ANDROID_MEMORY_CACHE_PERCENT)
      .build()
      .also { registerLowMemoryTrim(context, it::clear) }
  }
    .memoryCacheMaxSizePercentWhileInBackground(EMPTY_STRONG_CACHE_WHILE_HIDDEN)

internal actual fun registerLowMemoryTrim(context: PlatformContext, onTrim: () -> Unit) {
  context.applicationContext.registerComponentCallbacks(LowMemoryTrim(onTrim))
}
