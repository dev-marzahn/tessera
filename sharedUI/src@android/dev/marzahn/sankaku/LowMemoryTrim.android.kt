package dev.marzahn.sankaku

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import org.koin.core.scope.Scope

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

internal actual fun Scope.registerLowMemoryTrim(onTrim: () -> Unit) {
  registerLowMemoryTrim(get<Context>(), onTrim)
}

internal fun registerLowMemoryTrim(context: Context, onTrim: () -> Unit) {
  context.applicationContext.registerComponentCallbacks(LowMemoryTrim(onTrim))
}
