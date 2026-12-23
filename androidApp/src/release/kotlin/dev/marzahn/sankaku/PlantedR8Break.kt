package dev.marzahn.sankaku

import androidx.annotation.Keep
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing

@Keep
internal class PlantedR8Break {
  fun dispatcher(): CoroutineDispatcher = Dispatchers.Swing
}
