package dev.marzahn.sankaku.log

internal actual fun printToPlatformLog(entry: String) = System.err.print(entry)
