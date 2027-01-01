package dev.marzahn.sankaku

import android.content.Context
import android.content.Intent
import dev.marzahn.sankaku.log.CrashReports
import org.koin.core.module.Module

class AndroidLaunch(val crashReports: CrashReports, buildOverrides: () -> List<Module> = { emptyList() }) {
  val overrides by lazy(buildOverrides)
}

fun interface LaunchChoice {
  fun launch(context: Context, intent: Intent, installed: AndroidLaunch): AndroidLaunch
}

class LaunchCrashes(private val installed: CrashReports) {
  @Volatile
  private var launched: CrashReports? = null

  val current: CrashReports get() = launched ?: installed

  fun follow(launch: AndroidLaunch) {
    launched = launch.crashReports
  }
}
