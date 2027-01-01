package dev.marzahn.sankaku.shell

import androidx.compose.material3.SnackbarHostState
import dev.marzahn.sankaku.MessagesEffect
import dev.marzahn.sankaku.api.dto.UserSummary
import dev.marzahn.sankaku.auth.AuthState
import dev.marzahn.sankaku.auth.AuthState.SignedOut.Reason
import dev.marzahn.sankaku.features.auth.SignInController
import dev.marzahn.sankaku.testing.runCompositionWithoutUi
import dev.marzahn.sankaku.ui.Messages
import dev.marzahn.sankaku.ui.UserGestures
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExpiryAfterSignInTest {
  @Test
  fun signingInEndsTheExpirySoALaterOneIsShownAgain() = runCompositionWithoutUi {
    val auth = MutableStateFlow<AuthState>(AuthState.SignedOut(Reason.Expired))
    val snackbar = SnackbarHostState()
    val messages = Messages()
    lateinit var expiry: SessionExpiry
    setContent {
      expiry = rememberSessionExpiry(auth)
      MessagesEffect(snackbar, UserGestures(), expiry, messages, SignInController(), afterAction = {})
    }
    assertTrue(expiry.expired)
    change { assertNotNull(snackbar.currentSnackbarData).dismiss() }

    change { auth.value = AuthState.SignedIn(UserSummary("1", "me")) }
    assertFalse(expiry.expired)
    assertNull(snackbar.currentSnackbarData)

    change { auth.value = AuthState.SignedOut(Reason.Expired) }
    assertEquals("Session expired", snackbar.currentSnackbarData?.visuals?.message)
  }
}
