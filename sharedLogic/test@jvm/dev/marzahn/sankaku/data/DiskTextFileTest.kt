package dev.marzahn.sankaku.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class DiskTextFileTest {
  @Test
  fun aFailedStreamedWriteLeavesThePreviousFileReadableAndRemovesTheTempFile() {
    val dir = Files.createTempDirectory("disk-text-file-test").toFile()
    try {
      val target = File(dir, "tabs.json")
      val disk = DiskTextFile(target)
      val previous = """{"version":2,"activeIndex":0,"tabs":[]}"""
      disk.write(previous)

      val failingAfterFlush = object : KSerializer<Int> {
        override val descriptor: SerialDescriptor = ListSerializer(String.serializer()).descriptor

        override fun serialize(encoder: Encoder, value: Int) {
          val chunk = "x".repeat(4096)
          val composite = encoder.beginCollection(descriptor, value)
          repeat(value) { index ->
            if (index == 8) throw IOException("disk full")
            composite.encodeStringElement(descriptor, index, chunk)
          }
          composite.endStructure(descriptor)
        }

        override fun deserialize(decoder: Decoder): Int = error("unused")
      }

      assertFailsWith<IOException> {
        disk.writeJson(Json, failingAfterFlush, 16)
      }

      assertContentEquals(previous.toByteArray(Charsets.UTF_8), target.readBytes())
      assertFalse(File(dir, "${target.name}.tmp").exists())
    } finally {
      dir.deleteRecursively()
    }
  }
}
