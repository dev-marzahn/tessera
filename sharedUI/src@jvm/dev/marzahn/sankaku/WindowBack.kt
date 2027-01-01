package dev.marzahn.sankaku

import androidx.compose.runtime.Composable
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import dev.marzahn.sankaku.shell.BackOverrides
import org.koin.compose.koinInject

@Composable
fun WindowBackHandler(enabled: Boolean, goBack: () -> Unit, overrides: BackOverrides = koinInject()) {
  NavigationBackHandler(
    state = rememberNavigationEventState(NavigationEventInfo.None),
    isBackEnabled = enabled,
    onBackCompleted = { overrides.backOr(goBack) },
  )
}
