package proj.memorchess.axl.core.data

/** Runs [MarkAllLiveDirtyContract] against the in-memory backend. */
class TestInMemoryMarkAllLiveDirty : MarkAllLiveDirtyContract() {

  override suspend fun freshManager(): DatabaseQueryManager = InMemoryDatabaseQueryManager()
}
