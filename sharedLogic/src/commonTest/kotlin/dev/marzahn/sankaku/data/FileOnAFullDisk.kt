package dev.marzahn.sankaku.data

internal class FileOnAFullDisk(private val file: TextFile = InMemoryTextFile()) : TextFile by file {
  var full = true

  override fun write(text: String) {
    if (full) error("disk full")
    file.write(text)
  }
}
