package dev.marzahn.sankaku.auth

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

internal enum class SignOut { WhileRunning, ExpiredBeforeLaunch }

internal fun AuthSession.signOuts(): Flow<SignOut> = flow {
  var signedIn: Boolean? = null
  state.collect { state ->
    if (state is AuthState.Restoring) return@collect
    val now = state is AuthState.SignedIn
    val expired = state is AuthState.SignedOut && state.reason == AuthState.SignedOut.Reason.Expired
    if (signedIn == true && !now) emit(SignOut.WhileRunning)
    if (signedIn == null && expired) emit(SignOut.ExpiredBeforeLaunch)
    signedIn = now
  }
}
