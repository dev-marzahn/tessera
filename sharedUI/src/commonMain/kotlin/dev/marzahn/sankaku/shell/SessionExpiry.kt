package dev.marzahn.sankaku.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import dev.marzahn.sankaku.auth.AuthState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

internal enum class ExpiryPhase { None, Unannounced, Announced }

@Stable
internal class SessionExpiry(private val phase: MutableState<ExpiryPhase>) {
  val expired: Boolean get() = phase.value != ExpiryPhase.None

  val unannounced: Flow<Unit> =
    snapshotFlow { phase.value == ExpiryPhase.Unannounced }
      .filter { it }
      .map {}

  fun markAnnounced() {
    phase.value = ExpiryPhase.Announced
  }

  fun follow(auth: AuthState) {
    phase.value = when {
      auth is AuthState.SignedIn -> ExpiryPhase.None
      auth == AuthState.SignedOut(AuthState.SignedOut.Reason.Expired) && phase.value == ExpiryPhase.None ->
        ExpiryPhase.Unannounced
      else -> phase.value
    }
  }
}

@Composable
internal fun rememberSessionExpiry(auth: StateFlow<AuthState>): SessionExpiry {
  val phase = rememberSaveable { mutableStateOf(ExpiryPhase.None) }
  val expiry = remember(phase) { SessionExpiry(phase) }
  LaunchedEffect(expiry, auth) { auth.collect(expiry::follow) }
  return expiry
}
