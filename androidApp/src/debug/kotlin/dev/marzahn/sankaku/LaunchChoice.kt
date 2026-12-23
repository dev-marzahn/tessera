package dev.marzahn.sankaku

import dev.marzahn.sankaku.demo.DemoStorage
import dev.marzahn.sankaku.demo.SeedMedia
import dev.marzahn.sankaku.demo.androidDemoModules
import dev.marzahn.sankaku.demo.demoCrashReports
import java.io.File

internal val launchChoice = LaunchChoice { context, intent, installed ->
  if (!intent.getBooleanExtra("demo", false)) return@LaunchChoice installed
  val seedQueue = intent.getIntExtra("seedQueue", 0)
  val seedMedia = intent.getStringExtra("seedMediaDir")
    ?.takeIf { it.isNotBlank() }
    ?.let { SeedMedia.External.outside(File(it), purgeableRoot = context.cacheDir) }
    ?: SeedMedia.Bundled
  val storage = when {
    seedQueue > 0 -> DemoStorage.SeededDisk(seedQueue, seedMedia)
    intent.getBooleanExtra("demoDisk", false) -> DemoStorage.Disk
    else -> DemoStorage.Memory
  }
  AndroidLaunch(demoCrashReports()) { androidDemoModules(context, storage) }
}
