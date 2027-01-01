package dev.marzahn.sankaku.tabs

import dev.marzahn.sankaku.data.SavedJson
import dev.marzahn.sankaku.data.TextFile
import dev.marzahn.sankaku.data.nullIfDamaged
import dev.marzahn.sankaku.ui.Tip
import dev.marzahn.sankaku.ui.Tips
import kotlinx.serialization.Serializable

@Serializable
private data class SavedReopenHint(val holds: Int = 0)

fun migrateReopenHint(file: TextFile, tips: Tips) {
  val text = file.read() ?: return
  val holds = file.nullIfDamaged { SavedJson.decodeFromString<SavedReopenHint>(text) }?.holds ?: 0
  if (holds > 0) tips.used(Tip.ReopenHold)
  file.delete()
}
