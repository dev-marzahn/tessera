package dev.marzahn.tessera.walk

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until

private const val APP = "dev.marzahn.tessera"
private const val STEP_TIMEOUT_MS = 20_000L

internal fun step(name: String, actions: AppOnScreen.() -> Unit) {
  runCatching { AppOnScreen().actions() }
    .onFailure { throw AssertionError("$name: ${it.message ?: it}", it) }
}

internal class AppOnScreen {
  private val instrumentation = InstrumentationRegistry.getInstrumentation()
  private val device = UiDevice.getInstance(instrumentation)

  fun coldStart(keptPosts: Int) {
    device.executeShellCommand("am force-stop $APP")
    val context = instrumentation.context
    val launch = checkNotNull(context.packageManager.getLaunchIntentForPackage(APP)) { "$APP isn't installed" }
    context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("seedQueue", keptPosts))
  }

  fun waitFor(expected: BySelector): UiObject2 =
    device.wait(Until.findObject(expected.pkg(APP)), STEP_TIMEOUT_MS)
      ?: throw AssertionError("$expected didn't show within $STEP_TIMEOUT_MS ms")

  fun scrollDownTo(expected: BySelector, from: BySelector): UiObject2 {
    waitFor(from)
    val listThatOverflows = By.pkg(APP).scrollable(true).hasDescendant(from)
    device.findObject(listThatOverflows)?.scrollUntil(Direction.DOWN, Until.findObject(expected))
    return waitFor(expected)
  }

  fun back() {
    device.pressBack()
  }
}
