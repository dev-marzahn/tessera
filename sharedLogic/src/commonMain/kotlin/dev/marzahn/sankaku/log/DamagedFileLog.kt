package dev.marzahn.sankaku.log

fun logDamagedFile(name: String, cause: Throwable) {
  printToPlatformLog("Damaged saved file: $name\n${cause.withoutMessages()}")
}

internal expect fun printToPlatformLog(entry: String)
