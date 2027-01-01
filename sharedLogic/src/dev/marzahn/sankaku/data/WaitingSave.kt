package dev.marzahn.sankaku.data

interface WaitingSave {
  suspend fun saveNow()
}
