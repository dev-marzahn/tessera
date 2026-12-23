package dev.marzahn.sankaku

import android.content.Context
import dev.marzahn.sankaku.demo.DemoStorage
import dev.marzahn.sankaku.demo.QueueSeed
import dev.marzahn.sankaku.demo.androidDemoModules
import dev.marzahn.sankaku.demo.demoCrashReports
import org.koin.dsl.module
import java.io.File

internal val launchChoice = LaunchChoice { context, intent, _ ->
  val keptPosts = intent.getIntExtra("seedQueue", 0)
  val storage = if (keptPosts > 0) DemoStorage.SeededDisk(QueueSeed(keptPosts)) else DemoStorage.Memory
  AndroidLaunch(demoCrashReports()) {
    val selfContained = SelfContainedContext(context, files = freshFilesFolder(context))
    androidDemoModules(selfContained, storage) + module { single<Context> { selfContained } }
  }
}

private fun freshFilesFolder(context: Context): File = File(context.filesDir, "smoke").apply {
  deleteRecursively()
  mkdirs()
}
