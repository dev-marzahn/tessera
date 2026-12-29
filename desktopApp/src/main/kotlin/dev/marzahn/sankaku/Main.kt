package dev.marzahn.sankaku

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DefaultWindowExceptionHandlerFactory
import androidx.compose.ui.window.LocalWindowExceptionHandlerFactory
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowExceptionHandler
import androidx.compose.ui.window.WindowExceptionHandlerFactory
import androidx.compose.ui.window.awaitApplication
import androidx.compose.ui.window.rememberWindowState
import dev.marzahn.sankaku.data.FirstLaunch
import dev.marzahn.sankaku.data.SaveOnClose
import dev.marzahn.sankaku.di.appModules
import dev.marzahn.sankaku.di.startLoadingSeenHistory
import dev.marzahn.sankaku.di.startLoadingTabs
import dev.marzahn.sankaku.log.CrashReports
import dev.marzahn.sankaku.log.installUncaughtHandler
import dev.marzahn.sankaku.shell.GridRefresh
import dev.marzahn.sankaku.tabs.ClearViewed
import dev.marzahn.sankaku.tabs.NewTab
import dev.marzahn.sankaku.tabs.TabsController
import dev.marzahn.sankaku.tabs.UpNextState
import dev.marzahn.sankaku.tabs.reopenClosedSaying
import dev.marzahn.sankaku.ui.Messages
import dev.marzahn.sankaku.ui.components.Shortcuts
import dev.marzahn.sankaku.ui.components.isCommand
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.koin.core.context.startKoin
import java.awt.Desktop
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.system.exitProcess

fun main() = runBlocking { runApp(DesktopLaunch.Installed()) }

@OptIn(ExperimentalComposeUiApi::class)
suspend fun runApp(launch: DesktopLaunch) {
  val mainThread = Thread.currentThread()
  launch.crashReports.installUncaughtHandler(closesApp = { Thread.currentThread() === mainThread })
  LaunchFocus.remember()
  val focusRequests = Channel<Unit>(Channel.CONFLATED)
  if (!launch.claim { focusRequests.trySend(Unit) }) exitProcess(0)

  val koin = startKoin {
    modules(appModules(desktopPlatformModule(launch.crashReports), launch.overrides))
    startLoadingTabs()
    startLoadingSeenHistory()
  }.koin
  val tabs = koin.get<TabsController>()
  val navigator = koin.get<Navigator>()
  val refresh = koin.get<GridRefresh>()
  val clearViewed = koin.get<ClearViewed>()
  val newTab = koin.get<NewTab>()
  val upNext = koin.get<UpNextState>()
  val messages = koin.get<Messages>()
  val firstLaunch = koin.get<FirstLaunch>()
  val controlPort = ControlPort.fromProperty()?.also { it.requestLog = koin.get() }

  keepAccessibleFocusInBackground()
  withContext(controlPort?.animationSlowdown ?: EmptyCoroutineContext) {
    awaitApplication {
      LaunchedEffect(Unit) { Desktop.getDesktop().setQuitHandler { _, _ -> exitApplication() } }
      val windowState = rememberWindowState(width = 1280.dp, height = 860.dp)
      CompositionLocalProvider(
        LocalWindowExceptionHandlerFactory provides recordingWindowCrashes(launch.crashReports),
      ) {
        Window(
          onCloseRequest = ::exitApplication,
          title = "Tessera",
          icon = @Suppress("DEPRECATION") painterResource("icon.png"),
          state = windowState,
          onPreviewKeyEvent = {
            firstLaunch.accepted.value && tabShortcuts(it, tabs, upNext, newTab, refresh, clearViewed, messages)
          },
        ) {
          val accepted by firstLaunch.accepted.collectAsState()
          WindowBackHandler(enabled = accepted, goBack = navigator::goBack)
          LaunchedEffect(Unit) {
            delay(300)
            LaunchFocus.yieldFocus()
          }
          LaunchedEffect(Unit) { controlPort?.attach(window) }
          LaunchedEffect(Unit) {
            focusRequests.receiveAsFlow().collect {
              windowState.isMinimized = false
              window.toFront()
            }
          }
          App(onQuit = ::exitApplication)
        }
      }
    }
  }
  koin.get<SaveOnClose>().start().join()
  exitProcess(0)
}

@OptIn(ExperimentalComposeUiApi::class)
private fun recordingWindowCrashes(reports: CrashReports) = WindowExceptionHandlerFactory { window ->
  val default = DefaultWindowExceptionHandlerFactory.exceptionHandler(window)
  WindowExceptionHandler { error ->
    reports.record(error)
    default.onException(error)
  }
}

private fun tabShortcuts(
  event: KeyEvent,
  tabs: TabsController,
  upNext: UpNextState,
  newTab: NewTab,
  refresh: GridRefresh,
  clearViewed: ClearViewed,
  messages: Messages,
): Boolean {
  if (event.type != KeyEventType.KeyDown) return false
  val command = event.isCommand
  return when {
    event.key == Shortcuts.NextTabCommand.key && event.isCtrlPressed ->
      true.also { upNext.cycle(forward = !event.isShiftPressed) }
    command && event.isShiftPressed && event.key == Shortcuts.ReopenTabCommand.key ->
      true.also { tabs.reopenClosedSaying(messages) }
    command && event.isShiftPressed && Shortcuts.ClearViewed.matches(event.key) -> true.also { clearViewed() }
    command && event.key == Shortcuts.NewTab.key -> true.also { newTab.open() }
    command && event.key == Shortcuts.CloseTabCommand.key -> true.also { upNext.closeActive() }
    (command && event.key == Shortcuts.Refresh.key) || event.key == Shortcuts.Refresh.alias ->
      true.also { refresh.request() }
    else -> false
  }
}
