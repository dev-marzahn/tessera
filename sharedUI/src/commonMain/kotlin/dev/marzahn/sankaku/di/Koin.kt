package dev.marzahn.sankaku.di

import org.koin.core.module.Module

fun appModules(platform: Module, overrides: List<Module> = emptyList()): List<Module> =
  listOf(sharedModule, platform, shellModule, authModule, gridModule, postModule, booksModule) + overrides
