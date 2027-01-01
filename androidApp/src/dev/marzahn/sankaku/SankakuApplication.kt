package dev.marzahn.sankaku

import android.app.Application
import android.content.Context
import android.content.Intent
import dev.marzahn.sankaku.di.appModules
import dev.marzahn.sankaku.di.startLoadingSeenHistory
import dev.marzahn.sankaku.di.startLoadingTabs
import dev.marzahn.sankaku.log.installUncaughtHandler
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.mp.KoinPlatform

class SankakuApplication : Application() {
  private lateinit var installed: AndroidLaunch
  private lateinit var crashes: LaunchCrashes
  private lateinit var aliveUntilSaved: AliveUntilSaved

  override fun attachBaseContext(base: Context) {
    super.attachBaseContext(base)
    installed = AndroidLaunch(androidCrashReports(this))
    crashes = LaunchCrashes(installed.crashReports)
    installUncaughtHandler { crashes.current }
  }

  fun startKoinOnce(intent: Intent) {
    if (KoinPlatform.getKoinOrNull() != null) return
    val launch = launchChoice.launch(this, intent, installed)
    crashes.follow(launch)
    val platform = androidPlatformModule(launchDebugFlags(this, intent), launch.crashReports)
    val koin = startKoin {
      androidContext(this@SankakuApplication)
      modules(appModules(platform, launch.overrides))
      startLoadingTabs()
      startLoadingSeenHistory()
    }.koin
    aliveUntilSaved = AliveUntilSaved(this, koin.inject())
  }

  fun leftTheScreen() = aliveUntilSaved.save()
}
