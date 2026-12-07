package proj.memorchess.axl.core.data

/** Runs [ManualHoldContract] against the in-memory backend. */
class TestInMemoryManualHold : ManualHoldContract() {

  override suspend fun freshManager(): DatabaseQueryManager = InMemoryDatabaseQueryManager()
}
