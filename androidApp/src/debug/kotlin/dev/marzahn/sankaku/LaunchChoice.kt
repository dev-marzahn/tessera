package dev.marzahn.sankaku

import dev.marzahn.sankaku.demo.DemoStorage
import dev.marzahn.sankaku.demo.QueueSeed
import dev.marzahn.sankaku.demo.SeedMedia
import dev.marzahn.sankaku.demo.SeedUse
import dev.marzahn.sankaku.demo.androidDemoModules
import dev.marzahn.sankaku.demo.demoCrashReports
import org.koin.core.module.Module
import java.io.File

class DemoLaunch(buildOverrides: () -> List<Module>) : AndroidLaunch {
  override val crashReports = demoCrashReports()
  override val overrides by lazy(buildOverrides)
}

internal val launchChoice = LaunchChoice { context, intent, installed ->
  if (!intent.getBooleanExtra("demo", false)) return@LaunchChoice installed
  val seedQueue = intent.getIntExtra("seedQueue", 0)
  val seedMedia = intent.getStringExtra("seedMediaDir")
    ?.takeIf { it.isNotBlank() }
    ?.let { SeedMedia.External.outside(File(it), purgeableRoot = context.cacheDir) }
    ?: SeedMedia.Bundled
  val seedUse = if (intent.getBooleanExtra("seedHeavyUse", false)) SeedUse.Heavy else SeedUse.Fresh
  val storage = when {
    seedQueue > 0 -> DemoStorage.SeededDisk(QueueSeed(seedQueue, seedMedia, seedUse))
    intent.getBooleanExtra("demoDisk", false) -> DemoStorage.Disk
    else -> DemoStorage.Memory
  }
  DemoLaunch { androidDemoModules(context, storage) }
}
