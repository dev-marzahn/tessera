package dev.marzahn.sankaku.features.firstlaunch

internal sealed interface LaunchStep {
  data object AskFirst : LaunchStep

  data class ShowCrash(val report: String) : LaunchStep

  data object ShowSample : LaunchStep

  data object StartBrowsing : LaunchStep
}

internal fun launchStep(accepted: Boolean, crash: String?, sample: Boolean): LaunchStep = when {
  !accepted -> LaunchStep.AskFirst
  crash != null -> LaunchStep.ShowCrash(crash)
  sample -> LaunchStep.ShowSample
  else -> LaunchStep.StartBrowsing
}
