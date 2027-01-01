package dev.marzahn.sankaku

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.marzahn.sankaku.api.dto.UserSummary
import dev.marzahn.sankaku.auth.AuthState
import dev.marzahn.sankaku.auth.AuthState.SignedOut.Reason
import dev.marzahn.sankaku.features.auth.SignInController
import dev.marzahn.sankaku.shell.MenuBadge
import dev.marzahn.sankaku.shell.SessionExpiry
import dev.marzahn.sankaku.shell.menuBadge
import dev.marzahn.sankaku.shell.rememberSessionExpiry
import dev.marzahn.sankaku.ui.Messages
import dev.marzahn.sankaku.ui.UserGestures
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.Tag

@OptIn(ExperimentalTestApi::class)
@Tag("heavy")
@Tag("auth")
class SessionExpiredMessageTest {
  private val me = AuthState.SignedIn(UserSummary("1", "me"))
  private val expired = AuthState.SignedOut(Reason.Expired)

  private val auth = MutableStateFlow<AuthState>(AuthState.SignedOut(Reason.None))
  private var registry by mutableStateOf<SaveableStateRegistry?>(SaveableStateRegistry(null) { true })
  private lateinit var snackbar: SnackbarHostState
  private lateinit var expiry: SessionExpiry

  private val shownText: String? get() = snackbar.currentSnackbarData?.visuals?.message
  private val touchBadge: MenuBadge get() = menuBadge(expiry.expired, updateAvailable = false)

  private fun ComposeUiTest.start(initial: AuthState) {
    auth.value = initial
    val messages = Messages()
    val gestures = UserGestures()
    val signIn = SignInController()
    setContent {
      registry?.let { current ->
        CompositionLocalProvider(LocalSaveableStateRegistry provides current) {
          val shownOn = remember { SnackbarHostState() }
          snackbar = shownOn
          expiry = rememberSessionExpiry(auth)
          MessagesEffect(shownOn, gestures, expiry, messages, signIn, afterAction = {})
        }
      }
    }
    waitForIdle()
  }

  private fun ComposeUiTest.recreate() {
    val saved = runOnIdle { checkNotNull(registry).performSave() }
    registry = null
    waitForIdle()
    registry = SaveableStateRegistry(saved) { true }
    waitForIdle()
  }

  private fun ComposeUiTest.moveTo(next: AuthState) {
    auth.value = next
    waitForIdle()
  }

  private fun ComposeUiTest.dismiss() {
    runOnIdle { snackbar.currentSnackbarData?.dismiss() }
    waitForIdle()
  }

  @Test
  fun signedOutWithNoSessionARecreationShowsNoExpiry() = runComposeUiTest {
    start(AuthState.SignedOut(Reason.None))

    recreate()

    assertNull(shownText)
    assertEquals(MenuBadge.None, touchBadge)
  }

  @Test
  fun aRejectedRefreshShowsTheMessageOnceAcrossARecreation() = runComposeUiTest {
    start(me)

    moveTo(expired)
    assertEquals("Session expired", shownText)
    assertEquals(MenuBadge.Expired, touchBadge)

    dismiss()
    recreate()

    assertNull(shownText)
    assertEquals(MenuBadge.Expired, touchBadge)
  }

  @Test
  fun aSessionFoundExpiredAtLaunchShowsTheMessage() = runComposeUiTest {
    start(expired)

    assertEquals("Session expired", shownText)
    assertEquals(MenuBadge.Expired, touchBadge)
  }

  @Test
  fun aFailedSignInKeepsTheBadgeWithoutAnotherMessage() = runComposeUiTest {
    start(expired)
    dismiss()

    moveTo(AuthState.SignedOut(Reason.WrongCredentials))

    assertNull(shownText)
    assertEquals(MenuBadge.Expired, touchBadge)
  }

  @Test
  fun signingInClearsTheBadgeAndALaterExpiryShowsAgain() = runComposeUiTest {
    start(expired)
    dismiss()

    moveTo(me)
    assertEquals(MenuBadge.None, touchBadge)
    assertNull(shownText)

    moveTo(expired)
    assertEquals("Session expired", shownText)
    assertEquals(MenuBadge.Expired, touchBadge)
  }
}
