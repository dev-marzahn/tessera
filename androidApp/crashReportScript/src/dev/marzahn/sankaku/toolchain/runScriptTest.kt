package dev.marzahn.sankaku.toolchain

import org.jetbrains.amper.plugins.Input
import org.jetbrains.amper.plugins.TaskAction
import java.nio.file.Path

@TaskAction
fun runScriptTest(@Input scriptTest: Path) {
  val process = ProcessBuilder("bash", scriptTest.toString()).redirectErrorStream(true).start()
  process.inputStream.transferTo(System.out)
  check(process.waitFor() == 0) { "${scriptTest.fileName} failed" }
}
