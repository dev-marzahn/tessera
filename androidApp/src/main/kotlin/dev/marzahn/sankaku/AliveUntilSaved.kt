package dev.marzahn.sankaku

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import dev.marzahn.sankaku.data.SaveOnClose

class AliveUntilSaved(private val app: Context, saveOnClose: Lazy<SaveOnClose>) {
  private val saves by saveOnClose
  private val broadcast = "${app.packageName}.SAVE_BEFORE_REMOVED_TASK_IS_KILLED"

  private val runningReceiver = object : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
      val running = goAsync()
      saves.start().invokeOnCompletion { running.finish() }
    }
  }

  init {
    ContextCompat.registerReceiver(app, runningReceiver, IntentFilter(broadcast), ContextCompat.RECEIVER_NOT_EXPORTED)
  }

  fun save() {
    saves.start()
    val toThisApp = Intent(broadcast).setPackage(app.packageName).addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
    app.sendOrderedBroadcast(toThisApp, null)
  }
}
