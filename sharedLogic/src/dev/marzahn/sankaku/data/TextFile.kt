package dev.marzahn.sankaku.data

import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.json.Json

interface TextFile {
  val name: String

  fun read(): String?

  fun write(text: String)

  fun <T> writeJson(json: Json, serializer: SerializationStrategy<T>, value: T) {
    write(json.encodeToString(serializer, value))
  }

  fun delete()
}

fun interface TextFiles {
  fun named(name: String): TextFile
}

class InMemoryTextFile(private var text: String? = null, override val name: String = "in memory") : TextFile {
  override fun read(): String? = text

  override fun write(text: String) {
    this.text = text
  }

  override fun delete() {
    text = null
  }
}
