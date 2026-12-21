package dev.marzahn.sankaku

import org.koin.core.scope.Scope

internal expect fun Scope.registerLowMemoryTrim(onTrim: () -> Unit)
