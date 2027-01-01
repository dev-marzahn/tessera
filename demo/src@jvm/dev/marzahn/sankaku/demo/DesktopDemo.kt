package dev.marzahn.sankaku.demo

import dev.marzahn.sankaku.data.TextFiles
import dev.marzahn.sankaku.di.TABS_FILE_NAME
import dev.marzahn.sankaku.tabs.FileTabStateStore
import okio.Path.Companion.toOkioPath
import org.koin.core.module.Module
import java.nio.file.Files
import kotlin.time.Clock

private const val SEED_QUEUE_PROPERTY = "sankaku.debug.seedQueue"

fun seedQueueFromProperty(): QueueSeed? = System.getProperty(SEED_QUEUE_PROPERTY)?.let { value ->
  val keptCount = requireNotNull(value.toIntOrNull()?.takeIf { it > 0 }) {
    "$SEED_QUEUE_PROPERTY must be a positive whole number, not \"$value\""
  }
  QueueSeed(keptCount)
}

fun desktopDemoModules(seed: QueueSeed? = null): List<Module> {
  val scratch = Files.createTempDirectory("tessera-demo-").toFile()
  Runtime.getRuntime().addShutdownHook(Thread { scratch.deleteRecursively() })
  val textFiles = MemoryTextFiles()
  if (seed != null) textFiles.saveQueue(seed)
  return listOf(demoModule(scratch.toOkioPath(), textFiles))
}

private fun TextFiles.saveQueue(seed: QueueSeed) =
  FileTabStateStore(named(TABS_FILE_NAME)).save(DemoQueueSeed.savedTabs(seed, Clock.System.now().epochSeconds))
