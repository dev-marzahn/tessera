package dev.marzahn.sankaku.data

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class DiskTextFile(private val file: File) : TextFile {
  override val name: String get() = file.name

  override fun read(): String? = runCatching { file.readText() }.getOrNull()

  override fun write(text: String) {
    writeAtomically { out -> out.writer(Charsets.UTF_8).use { it.write(text) } }
  }

  @OptIn(ExperimentalSerializationApi::class)
  override fun <T> writeJson(json: Json, serializer: SerializationStrategy<T>, value: T) {
    writeAtomically { out -> json.encodeToStream(serializer, value, out) }
  }

  override fun delete() {
    file.delete()
  }

  private inline fun writeAtomically(write: (OutputStream) -> Unit) {
    file.parentFile?.mkdirs()
    val temp = File(file.parentFile, "${file.name}.tmp")
    try {
      FileOutputStream(temp).use(write)
      Files.move(
        temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE,
      )
    } finally {
      temp.delete()
    }
  }
}
