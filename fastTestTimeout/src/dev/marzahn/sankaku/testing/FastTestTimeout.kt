package dev.marzahn.sankaku.testing

import dev.marzahn.conventions.testing.toolchain.RequestedTests
import dev.marzahn.conventions.testing.toolchain.TESTS_VARIABLE
import org.junit.platform.launcher.LauncherSession
import org.junit.platform.launcher.LauncherSessionListener
import kotlin.time.Duration.Companion.minutes

private val timeout = 2.minutes
private val runTestTimeoutAfterThreadDump = timeout + 1.minutes

private val timeoutProperties = mapOf(
  "junit.jupiter.execution.timeout.default" to "${timeout.inWholeSeconds} s",
  "junit.jupiter.execution.timeout.mode" to "disabled_on_debug",
  "junit.jupiter.execution.timeout.thread.mode.default" to "SEPARATE_THREAD",
  "junit.jupiter.execution.timeout.threaddump.enabled" to "true",
  "kotlinx.coroutines.test.default_timeout" to runTestTimeoutAfterThreadDump.toString(),
)

class FastTestTimeout : LauncherSessionListener {
  override fun launcherSessionOpened(session: LauncherSession) {
    val runsHeavyTests = System.getenv(TESTS_VARIABLE) == RequestedTests.HEAVY.value
    if (!runsHeavyTests) timeoutProperties.forEach(System::setProperty)
  }
}
