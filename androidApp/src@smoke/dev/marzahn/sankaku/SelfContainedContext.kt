package dev.marzahn.sankaku

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Bundle
import java.io.File

internal class SelfContainedContext(app: Context, private val files: File) : ContextWrapper(app) {
  override fun getFilesDir(): File = files

  override fun startActivity(leavingTheApp: Intent) = Unit

  override fun startActivity(leavingTheApp: Intent, options: Bundle?) = Unit
}
