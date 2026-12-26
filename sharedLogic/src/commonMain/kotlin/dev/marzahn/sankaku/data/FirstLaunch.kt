package dev.marzahn.sankaku.data

import dev.marzahn.sankaku.bestEffort
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

@Serializable
private data class SavedFirstLaunch(val accepted: Boolean = false)

class FirstLaunch(private val file: TextFile) {
  private val _accepted = MutableStateFlow(
    file.readSaved<SavedFirstLaunch>()?.accepted ?: false,
  )
  val accepted: StateFlow<Boolean> = _accepted.asStateFlow()

  fun accept() {
    _accepted.value = true
    bestEffort { file.writeSaved(SavedFirstLaunch(accepted = true)) }
  }
}
