package proj.memorchess.axl.core.data

/** Runs [MarkAllLiveDirtyContract] against the browser's IndexedDB. */
class TestIndexedDbMarkAllLiveDirty : MarkAllLiveDirtyContract() {

  override suspend fun freshManager(): DatabaseQueryManager =
    getPlatformSpecificLocalDatabase().also { it.eraseAll() }
}
