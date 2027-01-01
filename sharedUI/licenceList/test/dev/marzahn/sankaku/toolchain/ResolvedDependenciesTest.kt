package dev.marzahn.sankaku.toolchain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ResolvedDependenciesTest {
  @Test
  fun readsModulesAndTheResolvedVersionsOfEachPlatform() {
    val expected = ResolvedDependencies(
      modules = setOf("logic"),
      librariesByPlatform = mapOf(
        "jvm" to setOf(LibraryVersion("org.example", "core", "2.0"), LibraryVersion("org.example", "io", "1.1")),
        "android" to setOf(LibraryVersion("org.example", "core", "2.0")),
      ),
    )

    assertEquals(expected, parseDependencies("app", KNOWN_OUTPUT))
  }

  @Test
  fun failsOnTextItDoesNotKnow() {
    val unknown = mapOf(
      "a suffix" to KNOWN_OUTPUT.replace("io:1.1", "io:1.1 (relocated)"),
      "a branch" to KNOWN_OUTPUT.replace("╰─── org.example:io", "+--- org.example:io"),
      "coordinates" to KNOWN_OUTPUT.replace("io:1.1", "io:1.1:linux"),
      "a tree's header" to KNOWN_OUTPUT.replace("- scope = RUNTIME", "- scope = runtime"),
      "the title" to KNOWN_OUTPUT.replace("Dependencies of module", "Libraries of module"),
      "a line between trees" to KNOWN_OUTPUT.replace("\nModule app", "\nmore\nModule app"),
    )

    unknown.forEach { (change, output) ->
      assertFailsWith<IllegalStateException>(change) { parseDependencies("app", output) }
    }
  }

  @Test
  fun failsWhenAPlatformHasNoTreeOfItsOwn() {
    assertFailsWith<IllegalStateException> {
      parseDependencies("app", KNOWN_OUTPUT.substringBeforeLast("\nModule app"))
    }
  }
}

private val KNOWN_OUTPUT = """
  WARNING: a setting has no effect
  Dependencies of module app:

  Module app
  │ - main
  │ - scope = RUNTIME
  │ - platforms = [jvm, android]
  ╰─── Module logic
       ╰─── logic:common:org.example:core:1.0
            ╰─── org.example:core:1.0 -> 2.0

  Module app
  │ - main
  │ - scope = RUNTIME
  │ - platforms = [jvm]
  ├─── Module logic
  │    ╰─── logic:common:org.example:core:1.0, implicit (because it is enabled)
  │         ╰─── org.example:core:1.0 -> 2.0
  │              ├─── org.example:unused:3.0 (c)
  │              ╰─── org.example:io:1.1
  ╰─── app:jvm:org.example:core:2.0
       ╰─── org.example:core:2.0 (*)

  Module app
  │ - main
  │ - scope = RUNTIME
  │ - platforms = [android]
  ╰─── app:android:org.example:core:2.0
       ╰─── org.example:core:2.0

""".trimIndent()
