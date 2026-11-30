package proj.memorchess.axl.core.data

/** Runs [MoveHoldStampContract] against the browser's IndexedDB. */
class TestIndexedDbMoveHoldStamp : MoveHoldStampContract() {

  override suspend fun freshManager(): DatabaseQueryManager =
    getPlatformSpecificLocalDatabase().also { it.eraseAll() }
}
