package proj.memorchess.axl.core.data

/** Runs [MoveHoldStampContract] against the in-memory backend. */
class TestInMemoryMoveHoldStamp : MoveHoldStampContract() {

  override suspend fun freshManager(): DatabaseQueryManager = InMemoryDatabaseQueryManager()
}
