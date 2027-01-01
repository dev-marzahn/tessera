package dev.marzahn.sankaku.data

import dev.marzahn.sankaku.log.logDamagedFile
import kotlinx.serialization.json.Json

val SavedJson = Json { ignoreUnknownKeys = true }

inline fun <reified T : Any> TextFile.readSaved(whenDamaged: (String) -> Unit = {}): T? {
  val text = read() ?: return null
  val saved = nullIfDamaged { SavedJson.decodeFromString<T>(text) }
  if (saved == null) whenDamaged(text)
  return saved
}

inline fun <T> TextFile.nullIfDamaged(read: () -> T): T? =
  runCatching(read).onFailure { logDamagedFile(name, it) }.getOrNull()

inline fun <reified T> TextFile.writeSaved(value: T) = write(SavedJson.encodeToString(value))
