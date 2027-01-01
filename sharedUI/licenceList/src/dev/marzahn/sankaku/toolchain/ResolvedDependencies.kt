package dev.marzahn.sankaku.toolchain

internal data class LibraryVersion(val group: String, val artifact: String, val version: String)

internal data class ResolvedDependencies(
  val modules: Set<String>,
  val librariesByPlatform: Map<String, Set<LibraryVersion>>,
)

internal fun resolvedDependencies(moduleName: String): ResolvedDependencies {
  val kotlin = checkNotNull(System.getenv("KOTLIN_CLI_WRAPPER_PATH")) { "Run the build with the ./kotlin script." }
  val process = ProcessBuilder(kotlin, "show", "dependencies", "--module=$moduleName", "--scope=runtime")
    .redirectError(ProcessBuilder.Redirect.INHERIT)
    .start()
  val output = process.inputStream.bufferedReader().use { it.readText() }
  check(process.waitFor() == 0) { "./kotlin show dependencies failed:\n$output" }
  return parseDependencies(moduleName, output)
}

internal fun parseDependencies(moduleName: String, output: String): ResolvedDependencies {
  val (beforeTrees, trees) = output.substringAfter("Dependencies of module $moduleName:\n", missingDelimiterValue = "")
    .split("\nModule $moduleName\n")
    .let { it.first() to it.drop(1).map(::parseTree) }
  check(beforeTrees.isBlank() && trees.isNotEmpty()) { unknownOutput(output) }

  val librariesByPlatform = trees.filter { it.platforms.size == 1 }.associate { it.platforms.single() to it.libraries }
  val platforms = trees.flatMap { it.platforms }.toSet()
  check(librariesByPlatform.keys == platforms && librariesByPlatform.values.none { it.isEmpty() }) {
    "./kotlin show dependencies lists no libraries for some of the platforms $platforms."
  }
  return ResolvedDependencies(trees.flatMap { it.modules }.toSet(), librariesByPlatform)
}

private class DependencyTree(
  val platforms: List<String>,
  val modules: List<String>,
  val libraries: Set<LibraryVersion>,
)

private fun parseTree(text: String): DependencyTree {
  val header = requireKnown(TreeHeader.matchAt(text, 0), text.lineSequence().first())
  val nodes = text.substring(header.range.last + 1).trimEnd().lines().map { line ->
    parseNode(requireKnown(NodeLine.matchEntire(line), line).groupValues[1])
  }
  return DependencyTree(
    platforms = header.groupValues[1].split(", "),
    modules = nodes.filterIsInstance<Node.Module>().map { it.name },
    libraries = nodes.filterIsInstance<Node.Library>().map { it.version }.toSet(),
  )
}

private sealed interface Node {
  data class Module(val name: String) : Node
  data class Library(val version: LibraryVersion) : Node
  data object Declaration : Node
  data object Constraint : Node
}

private fun parseNode(text: String): Node = when {
  DeclarationNode.matches(text) -> Node.Declaration
  ConstraintNode.matches(text) -> Node.Constraint
  else -> ModuleNode.matchEntire(text)?.let { Node.Module(it.groupValues[1]) } ?: parseLibrary(text)
}

private fun parseLibrary(text: String): Node.Library {
  val (group, artifact, requested, resolved) = requireKnown(LibraryNode.matchEntire(text), text).destructured
  return Node.Library(LibraryVersion(group, artifact, resolved.ifEmpty { requested }))
}

private fun <T : Any> requireKnown(match: T?, text: String): T =
  checkNotNull(match) { unknownOutput(text) }

private fun unknownOutput(text: String): String =
  "The licence list can't read this output of ./kotlin show dependencies:\n$text"

private val TreeHeader = Regex("""│ - main\n│ - scope = RUNTIME\n│ - platforms = \[(.+)]\n""")
private val NodeLine = Regex("""[│ ]*[├╰]─── (.+)""")
private val ModuleNode = Regex("""Module (\S+)""")
private val DeclarationNode = Regex("""[^\s:]+(?::[^\s:,]+){4}(?:, implicit(?: \(.+\))?)?""")
private val ConstraintNode = Regex("""[^\s:]+:[^\s:]+:[^\s:]+(?: -> [^\s:]+)? \(c\)""")
private val LibraryNode = Regex("""([^\s:]+):([^\s:]+):([^\s:]+)(?: -> ([^\s:]+))?(?: \(\*\))?""")
