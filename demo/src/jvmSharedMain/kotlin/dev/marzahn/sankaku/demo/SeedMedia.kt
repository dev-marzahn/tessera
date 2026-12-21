package dev.marzahn.sankaku.demo

import java.io.File

sealed interface SeedMedia {
  val marker: String

  data object Bundled : SeedMedia {
    override val marker: String = "bundled"
  }

  class External(val dir: File) : SeedMedia {
    init {
      require(dir.isDirectory) {
        "Seed media directory does not exist or is not a directory: ${dir.path}. " +
          "Generate it with demo/generate-real-media.sh and copy it outside the app's cache dir."
      }
      val required = DemoCatalogue.realMediaFileNames
      val unusable = required.filter { name ->
        val file = File(dir, name)
        !file.isFile || !file.canRead() || file.length() == 0L
      }
      require(unusable.isEmpty()) {
        "Seed media directory ${dir.path} is missing or cannot read ${unusable.size} of ${required.size} files: " +
          "${unusable.joinToString(limit = MAX_REPORTED_FILES)}. " +
          "Run demo/generate-real-media.sh and copy every file to ${dir.path}."
      }
    }

    override val marker: String = "external"

    companion object {
      private const val MAX_REPORTED_FILES = 5

      fun outside(dir: File, purgeableRoot: File): External {
        val mediaPath = dir.canonicalFile.toPath()
        val purgeablePath = purgeableRoot.canonicalFile.toPath()
        require(!mediaPath.startsWith(purgeablePath)) {
          "seedMediaDir (${dir.path}) must not be inside purgeable cache dir (${purgeableRoot.path}); " +
            "Android purges cache files under storage pressure. Place it under app filesDir instead."
        }
        return External(dir)
      }
    }
  }
}
