package dev.marzahn.sankaku.data

import kotlin.test.Test
import kotlin.test.assertTrue

class FirstLaunchTest {
  @Test
  fun continueIsKeptAcrossARestart() {
    val file = InMemoryTextFile()
    val first = FirstLaunch(file)
    first.accept()
    assertTrue(first.accepted.value)

    assertTrue(FirstLaunch(file).accepted.value)
  }
}
