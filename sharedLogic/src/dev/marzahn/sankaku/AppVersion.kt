package dev.marzahn.sankaku

import dev.marzahn.conventions.version.AppVersion

private const val VERSION_OF_A_BUILD_GIVEN_NONE = "0.0.0"

internal const val UNVERSIONED_APP_VERSION: String = "dev"

val APP_VERSION: String =
  if (AppVersion.NAME == VERSION_OF_A_BUILD_GIVEN_NONE) UNVERSIONED_APP_VERSION else AppVersion.NAME
