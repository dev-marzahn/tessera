package dev.marzahn.tessera.walk

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

private const val APP = "dev.marzahn.tessera"
private const val FIRST_GENERATED_POST = "portrait image"
private const val START_TIMEOUT_MS = 10_000L

@RunWith(AndroidJUnit4::class)
class AppWalk {
  @Test
  fun opensOnTheGeneratedPosts() {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val context = instrumentation.context
    val launch = checkNotNull(context.packageManager.getLaunchIntentForPackage(APP)) { "$APP isn't installed" }
    context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    val post = UiDevice.getInstance(instrumentation)
      .wait(Until.findObject(By.descStartsWith(FIRST_GENERATED_POST)), START_TIMEOUT_MS)
    assertNotNull("The grid never showed a generated post", post)
  }
}
