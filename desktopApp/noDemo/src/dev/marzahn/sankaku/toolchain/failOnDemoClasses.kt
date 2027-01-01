package dev.marzahn.sankaku.toolchain

import org.jetbrains.amper.plugins.Classpath
import org.jetbrains.amper.plugins.CompilationArtifact
import org.jetbrains.amper.plugins.Input
import org.jetbrains.amper.plugins.TaskAction
import java.net.URLClassLoader
import java.nio.file.Path
import java.util.jar.JarFile

@TaskAction
fun failOnDemoClasses(@Input appClasspath: Classpath, @Input demo: CompilationArtifact) {
  val demoClasses = classFilesIn(demo.artifact)
  check(demoClasses.isNotEmpty()) { "${demo.artifact} has no classes to look for" }
  val leaked = firstFoundOn(appClasspath.resolvedFiles, demoClasses)
  check(leaked == null) { "The app contains the demo module: $leaked is on its runtime classpath" }
}

private fun classFilesIn(jar: Path): List<String> = JarFile(jar.toFile()).use { file ->
  file.entries().asSequence().map { it.name }.filter { it.endsWith(".class") }.toList()
}

private fun firstFoundOn(classpath: List<Path>, classFiles: List<String>): String? {
  val urls = classpath.map { it.toUri().toURL() }.toTypedArray()
  return URLClassLoader(urls, null).use { loader -> classFiles.firstOrNull { loader.findResource(it) != null } }
}
