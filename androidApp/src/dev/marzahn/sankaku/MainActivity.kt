package dev.marzahn.sankaku

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.marzahn.conventions.features.Features

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)
    (application as SankakuApplication).startKoinOnce(intent)

    setContent {
      App(onQuit = ::finishAndRemoveTask, showsQueueWall = Features.QUEUE_WALL)
    }
  }

  override fun onStop() {
    super.onStop()
    (application as SankakuApplication).leftTheScreen()
  }
}
