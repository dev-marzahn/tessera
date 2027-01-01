package dev.marzahn.sankaku

import io.kotest.property.Arb
import io.kotest.property.Exhaustive
import io.kotest.property.arbitrary.orNull
import io.kotest.property.arbitrary.string
import io.kotest.property.arbitrary.withEdgecases
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SafeOnlyTest {
  @Test
  fun safeOnlyTurnsOnForTheExtraOrATrueProperty() = runTest {
    val anyProperty = Arb.string(0..12).orNull().withEdgecases(null, "\n", "false", "true\n", "TRUE")
    checkAll(anyProperty) { property ->
      assertTrue(safeOnlyRequested(extra = true, property = property))
    }
    checkAll(Exhaustive.of("true", "TRUE", "True", "true\n", " true ")) { property ->
      assertTrue(safeOnlyRequested(extra = false, property = property))
    }
    checkAll(Exhaustive.of(null, "", " ", "\n", "false", "FALSE", "1", "yes", "true1", "tru")) { property ->
      assertFalse(safeOnlyRequested(extra = false, property = property))
    }
  }
}
