package proj.memorchess.axl.test_util

import kotlinx.coroutines.CompletableDeferred
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.DatabaseQueryManager
import proj.memorchess.axl.core.data.PositionKey

/**
 * [DatabaseQueryManager] decorator that holds [getPosition] for [gatedKey] until [gate] completes,
 * so a test can interleave a mutation with an in-flight load. The row is read before the gate, so
 * the load sees the state from when it started. Other operations delegate unchanged.
 */
class GatingDatabaseQueryManager(
  private val delegate: DatabaseQueryManager,
  private val gatedKey: PositionKey,
) : DatabaseQueryManager by delegate {

  val gate: CompletableDeferred<Unit> = CompletableDeferred()

  override suspend fun getPosition(positionKey: PositionKey): DataNode? {
    val row = delegate.getPosition(positionKey)
    if (positionKey == gatedKey) gate.await()
    return row
  }
}
