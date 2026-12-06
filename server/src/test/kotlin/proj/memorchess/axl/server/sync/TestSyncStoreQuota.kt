package proj.memorchess.axl.server.sync

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.string.shouldContain
import kotlin.test.Test
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DevicePlatform
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.core.sync.EdgeRepertoireTagSyncRow
import proj.memorchess.axl.core.sync.EdgeSyncRow
import proj.memorchess.axl.core.sync.NodeSyncRow
import proj.memorchess.axl.core.sync.RepertoireSyncRow
import proj.memorchess.axl.core.sync.SettingSyncRow
import proj.memorchess.axl.core.sync.SyncPushRequest
import proj.memorchess.axl.server.auth.UserId
import proj.memorchess.axl.server.db.PostgresTestDb
import proj.memorchess.axl.testpositions.TestPositions.unused

/**
 * Verifies the per user row count quota [SyncStore.push] enforces on each resource but settings.
 */
internal class TestSyncStoreQuota {

  private val serverNow = Instant.fromEpochMilliseconds(1_000_000)

  private fun node(key: PositionKey, seq: Long = 1) =
    NodeSyncRow(
      positionKey = key,
      dueDate = serverNow,
      lastReview = null,
      firstReview = null,
      stability = 1.5,
      difficulty = 5.0,
      reps = 0,
      lapses = 0,
      phase = "REVIEW",
      step = 0,
      isDeleted = false,
      updatedAt = serverNow,
      originDevice = DeviceId("device-a"),
      deviceSeq = DeviceSeq(seq),
    )

  private fun edge(origin: PositionKey, destination: PositionKey, seq: Long = 1) =
    EdgeSyncRow(
      origin = origin,
      destination = destination,
      move = "e4",
      marking = MoveMarking.TO_REMEMBER,
      isDeleted = false,
      updatedAt = serverNow,
      originDevice = DeviceId("device-a"),
      deviceSeq = DeviceSeq(seq),
    )

  private fun repertoire(id: String, seq: Long = 1) =
    RepertoireSyncRow(
      id = id,
      name = id,
      color = RepertoireColor.WHITE,
      isDeleted = false,
      updatedAt = serverNow,
      originDevice = DeviceId("device-a"),
      deviceSeq = DeviceSeq(seq),
    )

  private fun tag(
    origin: PositionKey,
    destination: PositionKey,
    repertoireId: String,
    seq: Long = 1,
  ) =
    EdgeRepertoireTagSyncRow(
      origin = origin,
      destination = destination,
      repertoireId = repertoireId,
      move = "e4",
      isDeleted = false,
      updatedAt = serverNow,
      originDevice = DeviceId("device-a"),
      deviceSeq = DeviceSeq(seq),
    )

  private fun setting(key: String, seq: Long = 1) =
    SettingSyncRow(
      key = key,
      value = "v",
      isDeleted = false,
      updatedAt = serverNow,
      originDevice = DeviceId("device-a"),
      deviceSeq = DeviceSeq(seq),
    )

  private fun fresh(): PositionKey = unused(1).single()

  /** A fresh user with one registered device, which pushing now requires. */
  private suspend fun newUser(store: SyncStore): UserId {
    val user = PostgresTestDb.newUserId()
    store.registerDevice(user, DEVICE, DevicePlatform.JVM, afterReset = false, serverNow)
    return user
  }

  @Test
  fun `refuses a push that would cross the node cap`() = runTest {
    val store = SyncStore(PostgresTestDb.dataSource(), maxNodesPerUser = 1)
    val user = newUser(store)
    store.push(
      user,
      DEVICE,
      SyncPushRequest(listOf(node(fresh())), emptyList(), emptyList(), device = DEVICE),
      serverNow,
    )

    val exception =
      shouldThrow<QuotaExceededException> {
        store.push(
          user,
          DEVICE,
          SyncPushRequest(listOf(node(fresh())), emptyList(), emptyList(), device = DEVICE),
          serverNow,
        )
      }
    exception.message shouldContain "1"
  }

  @Test
  fun `updating an already owned node at the cap is not refused`() = runTest {
    val store = SyncStore(PostgresTestDb.dataSource(), maxNodesPerUser = 1)
    val user = newUser(store)
    val key = fresh()
    store.push(
      user,
      DEVICE,
      SyncPushRequest(listOf(node(key, seq = 1)), emptyList(), emptyList(), device = DEVICE),
      serverNow,
    )

    store
      .push(
        user,
        DEVICE,
        SyncPushRequest(listOf(node(key, seq = 2)), emptyList(), emptyList(), device = DEVICE),
        serverNow,
      )
      .rejected
      .shouldBeEmpty()
  }

  @Test
  fun `refuses a push that would cross the edge cap`() = runTest {
    val store = SyncStore(PostgresTestDb.dataSource(), maxEdgesPerUser = 1)
    val user = newUser(store)
    store.push(
      user,
      DEVICE,
      SyncPushRequest(
        emptyList(),
        listOf(edge(fresh(), fresh())),
        emptyList(),
        device = DEVICE,
      ),
      serverNow,
    )

    shouldThrow<QuotaExceededException> {
      store.push(
        user,
        DEVICE,
        SyncPushRequest(
          emptyList(),
          listOf(edge(fresh(), fresh())),
          emptyList(),
          device = DEVICE,
        ),
        serverNow,
      )
    }
  }

  @Test
  fun `updating an already owned edge at the cap is not refused`() = runTest {
    val store = SyncStore(PostgresTestDb.dataSource(), maxEdgesPerUser = 1)
    val user = newUser(store)
    val origin = fresh()
    val destination = fresh()
    store.push(
      user,
      DEVICE,
      SyncPushRequest(
        emptyList(),
        listOf(edge(origin, destination, seq = 1)),
        emptyList(),
        device = DEVICE,
      ),
      serverNow,
    )

    store
      .push(
        user,
        DEVICE,
        SyncPushRequest(
          emptyList(),
          listOf(edge(origin, destination, seq = 2)),
          emptyList(),
          device = DEVICE,
        ),
        serverNow,
      )
      .rejected
      .shouldBeEmpty()
  }

  @Test
  fun `refuses a push that would cross the repertoire cap`() = runTest {
    val store = SyncStore(PostgresTestDb.dataSource(), maxRepertoiresPerUser = 1)
    val user = newUser(store)
    store.push(
      user,
      DEVICE,
      SyncPushRequest(
        emptyList(),
        emptyList(),
        emptyList(),
        repertoires = listOf(repertoire("italian-game")),
        device = DEVICE,
      ),
      serverNow,
    )

    shouldThrow<QuotaExceededException> {
      store.push(
        user,
        DEVICE,
        SyncPushRequest(
          emptyList(),
          emptyList(),
          emptyList(),
          repertoires = listOf(repertoire("french-defense")),
          device = DEVICE,
        ),
        serverNow,
      )
    }
  }

  @Test
  fun `refuses a push that would cross the tag cap`() = runTest {
    val store = SyncStore(PostgresTestDb.dataSource(), maxTagsPerUser = 1)
    val user = newUser(store)
    val firstEdge = edge(fresh(), fresh())
    val secondEdge = edge(fresh(), fresh())
    store.push(
      user,
      DEVICE,
      SyncPushRequest(
        emptyList(),
        listOf(firstEdge, secondEdge),
        emptyList(),
        tags = listOf(tag(firstEdge.origin, firstEdge.destination, "italian-game")),
        device = DEVICE,
      ),
      serverNow,
    )

    shouldThrow<QuotaExceededException> {
      store.push(
        user,
        DEVICE,
        SyncPushRequest(
          emptyList(),
          emptyList(),
          emptyList(),
          tags = listOf(tag(secondEdge.origin, secondEdge.destination, "italian-game")),
          device = DEVICE,
        ),
        serverNow,
      )
    }
  }

  @Test
  fun `settings never count against any quota`() = runTest {
    // Every capped resource is at its cap of zero; only settings, which has none, may still write.
    val store =
      SyncStore(
        PostgresTestDb.dataSource(),
        maxNodesPerUser = 0,
        maxEdgesPerUser = 0,
        maxRepertoiresPerUser = 0,
        maxTagsPerUser = 0,
      )
    val user = newUser(store)

    store
      .push(
        user,
        DEVICE,
        SyncPushRequest(emptyList(), emptyList(), listOf(setting("theme")), device = DEVICE),
        serverNow,
      )
      .rejected
      .shouldBeEmpty()
  }

  private companion object {
    val DEVICE = DeviceId("88888888-8888-4888-8888-888888888888")
  }
}
