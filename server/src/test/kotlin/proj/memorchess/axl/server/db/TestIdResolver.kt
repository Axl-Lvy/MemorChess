package proj.memorchess.axl.server.db

import io.kotest.matchers.maps.shouldBeEmpty
import io.kotest.matchers.maps.shouldHaveSize
import io.kotest.matchers.shouldBe
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.Test
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.unused

internal class TestIdResolver {

  private fun key(): PositionKey = unused(1).single()

  @Test
  fun anEmptyBatchTouchesNothing() {
    PostgresTestDb.dataSource().connection.use { connection ->
      connection.resolvePositionIds(emptyList()).shouldBeEmpty()
      connection.resolveEdgeIds(emptyList()).shouldBeEmpty()
    }
  }

  @Test
  fun aSinglePositionGetsAnId() {
    val k = key()
    PostgresTestDb.dataSource().connection.use { connection ->
      val ids = connection.resolvePositionIds(listOf(k))
      ids shouldHaveSize 1
      (ids.getValue(k) > 0) shouldBe true
    }
  }

  @Test
  fun resolvingTheSameKeyTwiceReturnsTheSameId() {
    val k = key()
    PostgresTestDb.dataSource().connection.use { connection ->
      val first = connection.resolvePositionIds(listOf(k)).getValue(k)
      val second = connection.resolvePositionIds(listOf(k)).getValue(k)
      second shouldBe first
    }
  }

  @Test
  fun resolvesTheSameIdForTheSameKey() {
    PostgresTestDb.dataSource().connection.use { connection ->
      val first = connection.resolvePositionIds(listOf(AFTER_E4)).getValue(AFTER_E4)
      val second = connection.resolvePositionIds(listOf(AFTER_E4)).getValue(AFTER_E4)
      second shouldBe first
    }
  }

  @Test
  fun aDuplicateWithinOneBatchCollapses() {
    val k = key()
    PostgresTestDb.dataSource().connection.use { connection ->
      connection.resolvePositionIds(listOf(k, k, k)) shouldHaveSize 1
    }
  }

  @Test
  fun aMixOfNewAndExistingKeysAllResolve() {
    val existing = key()
    val fresh = key()
    PostgresTestDb.dataSource().connection.use { connection ->
      connection.resolvePositionIds(listOf(existing))
      connection.resolvePositionIds(listOf(existing, fresh)) shouldHaveSize 2
    }
  }

  @Test
  fun anEdgeResolvesAndIsStableAcrossCalls() {
    val identity = EdgeIdentity(key(), key(), "e4")
    PostgresTestDb.dataSource().connection.use { connection ->
      val first = connection.resolveEdgeIds(listOf(identity)).getValue(identity)
      val second = connection.resolveEdgeIds(listOf(identity)).getValue(identity)
      second shouldBe first
    }
  }

  @Test
  fun twoEdgesSharingAnOriginBothResolve() {
    val origin = key()
    val first = EdgeIdentity(origin, key(), "e4")
    val second = EdgeIdentity(origin, key(), "d4")
    PostgresTestDb.dataSource().connection.use { connection ->
      connection.resolveEdgeIds(listOf(first, second)) shouldHaveSize 2
    }
  }

  @Test
  fun concurrentOverlappingBatchesDoNotDeadlock() {
    // Batches are sorted by key so overlapping inserts take locks in one order. Unsorted, this
    // fails with "deadlock detected" instead of hanging.
    val shared = (1..40).map { key() }
    val pool = Executors.newFixedThreadPool(4)
    try {
      val tasks =
        (1..4).map { worker ->
          Callable {
            val order = if (worker % 2 == 0) shared.reversed() else shared
            PostgresTestDb.dataSource().connection.use { connection ->
              connection.autoCommit = false
              connection.resolvePositionIds(order)
              connection.commit()
            }
            true
          }
        }
      pool.invokeAll(tasks).forEach { it.get() shouldBe true }
    } finally {
      pool.shutdownNow()
    }
  }
}
