package dev.marzahn.sankaku.data

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class AppDataMigrationTest {
  private val root = Files.createTempDirectory("app-data-migration").toFile()
  private val old = File(root, "Sankaku")
  private val new = File(root, "Tessera")

  @AfterTest
  fun cleanUp() {
    root.deleteRecursively()
  }

  private fun File.put(name: String, text: String) {
    mkdirs()
    File(this, name).writeText(text)
  }

  private fun File.text(name: String) = File(this, name).readText()

  @Test
  fun leavesTheOldLockBehindAndRemovesItOnceNothingHoldsIt() {
    old.put("tabs.json", "tabs")
    old.put("instance.lock", "12345\n")

    AppDataMigration.run(old, new)

    assertEquals("tabs", new.text("tabs.json"))
    assertFalse(File(new, "instance.lock").exists())
    assertFalse(old.exists())
  }
}
