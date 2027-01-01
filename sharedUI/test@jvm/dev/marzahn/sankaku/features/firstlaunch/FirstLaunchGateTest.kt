package dev.marzahn.sankaku.features.firstlaunch

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.marzahn.sankaku.App
import dev.marzahn.sankaku.FIRST_LAUNCH_FILE
import dev.marzahn.sankaku.PRIVACY_FILE
import dev.marzahn.sankaku.data.FirstLaunch
import dev.marzahn.sankaku.data.InMemoryTextFile
import dev.marzahn.sankaku.data.PrivacySettings
import dev.marzahn.sankaku.data.TextFile
import dev.marzahn.sankaku.features.crash.CrashDismissTag
import dev.marzahn.sankaku.features.crash.CrashNoticeTag
import dev.marzahn.sankaku.log.CrashReports
import dev.marzahn.sankaku.testing.TestKoin
import dev.marzahn.sankaku.testing.mockEngine
import dev.marzahn.sankaku.testing.settleWith
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.jupiter.api.Tag
import org.koin.mp.KoinPlatform
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("first-launch")
class FirstLaunchGateTest {
  private val dispatcher = StandardTestDispatcher()
  private val onDispatcher = ComposeUiTestConfig(effectContext = dispatcher)
  private val requests = AtomicInteger()
  private val hosts: MutableSet<String> = ConcurrentHashMap.newKeySet()
  private val firstLaunchFile = InMemoryTextFile()

  private val crashFile = InMemoryTextFile()

  private val fixture = TestKoin(dispatcher = dispatcher) {
    mockEngine(dispatcher) {
      requests.incrementAndGet()
      hosts += it.url.host
      respondError(HttpStatusCode.NotFound)
    }
  }

  private fun start(firstLaunch: TextFile = firstLaunchFile, privacy: TextFile = InMemoryTextFile()) {
    fixture.start(
      overrides = {
        single<TextFile>(FIRST_LAUNCH_FILE) { firstLaunch }
        single<TextFile>(PRIVACY_FILE) { privacy }
        single { CrashReports(crashFile) }
      },
    )
  }

  private fun ComposeUiTest.settle() = settleWith(dispatcher)

  @AfterTest
  fun stop() = fixture.stop()

  @Test
  fun nothingIsRequestedUntilContinue() = runComposeUiTest(onDispatcher) {
    start()
    setContent { App(onQuit = {}) }
    settle()
    onNodeWithTag(FirstLaunchTag).assertIsDisplayed()
    onNodeWithText(FirstLaunchAbout).assertIsDisplayed()
    onNodeWithText(FirstLaunchRisk).assertIsDisplayed()
    onNodeWithText(FirstLaunchAge).assertIsDisplayed()
    mainClock.advanceTimeBy(5_000)
    settle()
    assertEquals(0, requests.get())

    onNodeWithTag(FirstLaunchContinueTag).performClick()
    settle()
    assertTrue(requests.get() > 0)
    onNodeWithTag(FirstLaunchTag).assertDoesNotExist()
    assertTrue(KoinPlatform.getKoin().get<FirstLaunch>().accepted.value)
    assertTrue("api.github.com" in hosts, hosts.toString())
  }

  @Test
  fun aCrashNoticeWaitsForContinueThenDismissStartsTheApp() = runComposeUiTest(onDispatcher) {
    CrashReports(crashFile).record(IllegalStateException())
    start()
    setContent { App(onQuit = {}) }
    settle()
    onNodeWithTag(FirstLaunchTag).assertIsDisplayed()
    onNodeWithTag(CrashNoticeTag).assertDoesNotExist()

    onNodeWithTag(FirstLaunchContinueTag).performClick()
    settle()
    onNodeWithTag(CrashNoticeTag).assertIsDisplayed()
    mainClock.advanceTimeBy(5_000)
    settle()
    assertTrue("api.github.com" in hosts, hosts.toString())
    assertTrue(hosts.none { "sankaku" in it }, hosts.toString())

    onNodeWithTag(CrashDismissTag).performClick()
    settle()
    assertTrue(hosts.any { "sankaku" in it }, hosts.toString())
    onNodeWithTag(CrashNoticeTag).assertDoesNotExist()
    assertNull(crashFile.read())
  }

  @Test
  fun quitExitsWithoutAcceptingOrLoading() = runComposeUiTest(onDispatcher) {
    start()
    var quits = 0
    setContent { App(onQuit = { quits++ }) }
    onNodeWithTag(FirstLaunchQuitTag).performClick()
    settle()

    assertEquals(1, quits)
    assertFalse(KoinPlatform.getKoin().get<FirstLaunch>().accepted.value)
    onNodeWithTag(FirstLaunchTag).assertIsDisplayed()
    assertEquals(0, requests.get())
    assertFalse(FirstLaunch(firstLaunchFile).accepted.value)
  }

  @Test
  fun onceAcceptedTheNextLaunchGoesStraightToTheApp() = runComposeUiTest(onDispatcher) {
    FirstLaunch(firstLaunchFile).accept()
    start()
    setContent { App(onQuit = {}) }
    settle()
    assertTrue(requests.get() > 0)
    onNodeWithTag(FirstLaunchTag).assertDoesNotExist()
  }

  @Test
  fun continueLeavesTheGOnlyDefaultsAsTheyWere() = runComposeUiTest(onDispatcher) {
    start()
    setContent { App(onQuit = {}) }
    onNodeWithTag(FirstLaunchContinueTag).performClick()
    settle()

    val privacy = KoinPlatform.getKoin().get<PrivacySettings>()
    assertFalse(privacy.gOnlySwitch.value)
    assertFalse(privacy.alwaysStartGOnly.value)
  }

  @Test
  fun alwaysStartInGOnlyStillStartsInGOnlyPastTheScreen() = runComposeUiTest(onDispatcher) {
    val privacyFile = InMemoryTextFile().also { PrivacySettings(it).setAlwaysStartGOnly(true) }
    start(privacy = privacyFile)
    setContent { App(onQuit = {}) }
    onNodeWithTag(FirstLaunchContinueTag).performClick()
    settle()

    assertTrue(KoinPlatform.getKoin().get<PrivacySettings>().gOnly.value)
  }
}
