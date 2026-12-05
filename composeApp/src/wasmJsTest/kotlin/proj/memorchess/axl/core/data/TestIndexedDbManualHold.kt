package proj.memorchess.axl.core.data

/** Runs [ManualHoldContract] against the browser's IndexedDB. */
class TestIndexedDbManualHold : ManualHoldContract() {

  override suspend fun freshManager(): DatabaseQueryManager =
    getPlatformSpecificLocalDatabase().also { it.eraseAll() }
}
