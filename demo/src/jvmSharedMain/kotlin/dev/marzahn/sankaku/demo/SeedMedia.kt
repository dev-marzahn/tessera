package dev.marzahn.sankaku.demo

import java.io.File

sealed interface SeedMedia {
  val marker: String

  data object Bundled : SeedMedia {
    override val marker: String = "bundled"
  }

  data class External(val dir: File) : SeedMedia {
    override val marker: String = "external"
  }
}
