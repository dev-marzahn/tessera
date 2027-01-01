package dev.marzahn.sankaku.log

internal val Throwable.typeName: String get() = javaClass.name

internal fun Throwable.frames(): List<String> =
  stackTrace.map { "${it.className}.${it.methodName}(${it.fileName ?: "Unknown Source"}:${it.lineNumber})" }

fun installUncaughtHandler(closesApp: () -> Boolean = { true }, recordTo: () -> CrashReports) {
  val previous = Thread.getDefaultUncaughtExceptionHandler()
  val lock = Any()
  Thread.setDefaultUncaughtExceptionHandler { thread, error ->
    try {
      synchronized(lock) { if (runCatching(closesApp).getOrDefault(true)) recordTo().record(error) }
    } finally {
      if (previous != null) {
        previous.uncaughtException(thread, error)
      } else {
        System.err.print("Exception in thread \"${thread.name}\" ")
        error.printStackTrace(System.err)
      }
    }
  }
}
