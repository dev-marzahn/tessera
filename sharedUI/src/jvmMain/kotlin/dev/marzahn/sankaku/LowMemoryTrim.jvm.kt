package dev.marzahn.sankaku

import org.koin.core.scope.Scope

internal actual fun Scope.registerLowMemoryTrim(onTrim: () -> Unit) = Unit
