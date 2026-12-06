package proj.memorchess.axl.server.sync

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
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
import proj.memorchess.axl.server.db.resolvePositionIds
import proj.memorchess.axl.testpositions.TestPositions.unused

internal class TestSyncStoreDeleteUser {

  private val store = SyncStore(PostgresTestDb.dataSource())

  /** A fresh user with one registered device, which pushing now requires. */
  private suspend fun newUser(): UserId {
    val user = PostgresTestDb.newUserId()
    store.registerDevice(user, DEVICE, DevicePlatform.JVM, afterReset = false, serverNow)
    return user
  }

  private val serverNow = Instant.fromEpochMilliseconds(1_000_000)

  private fun fresh(): PositionKey = unused(1).single()

  private suspend fun populate(user: UserId, origin: PositionKey, destination: PositionKey) {
    store.push(
      user,
      DEVICE,
      SyncPushRequest(
        nodes =
          listOf(
            NodeSyncRow(
              positionKey = origin,
              dueDate = serverNow,
              lastReview = null,
              firstReview = null,
              stability = 1.0,
              difficulty = 1.0,
              reps = 0,
              lapses = 0,
              phase = "NEW",
              step = 0,
              isDeleted = false,
              updatedAt = serverNow,
              originDevice = DeviceId("device-a"),
              deviceSeq = DeviceSeq(1),
            ),
          ),
        edges =
          listOf(
            EdgeSyncRow(
              origin = origin,
              destination = destination,
              move = "e4",
              marking = MoveMarking.TO_REMEMBER,
              isDeleted = false,
              updatedAt = serverNow,
              originDevice = DeviceId("device-a"),
              deviceSeq = DeviceSeq(1),
            ),
          ),
        settings =
          listOf(
            SettingSyncRow(
              key = "theme",
              value = "dark",
              isDeleted = false,
              updatedAt = serverNow,
              originDevice = DeviceId("device-a"),
              deviceSeq = DeviceSeq(1),
            ),
          ),
        repertoires =
          listOf(
            RepertoireSyncRow(
              id = "italian-game",
              name = "Italian Game",
              color = RepertoireColor.WHITE,
              isDeleted = false,
              updatedAt = serverNow,
              originDevice = DeviceId("device-a"),
              deviceSeq = DeviceSeq(1),
            ),
          ),
        tags =
          listOf(
            EdgeRepertoireTagSyncRow(
              origin = origin,
              destination = destination,
              repertoireId = "italian-game",
              move = "e4",
              isDeleted = false,
              updatedAt = serverNow,
              originDevice = DeviceId("device-a"),
              deviceSeq = DeviceSeq(1),
            ),
          ),
        device = DEVICE,
      ),
      serverNow,
    )
  }

  @Test
  fun deletingAUserRemovesEveryOneOfItsRows() = runTest {
    val user = newUser()
    val origin = fresh()
    populate(user, origin, fresh())

    store.registerDevice(user, DEVICE, DevicePlatform.JVM, afterReset = false, serverNow)

    store.deleteUser(user)

    store.registerDevice(user, DEVICE, DevicePlatform.JVM, afterReset = false, serverNow)
    val page = store.pull(user, DEVICE, null, 100, serverNow)
    page.nodes.shouldBeEmpty()
    page.edges.shouldBeEmpty()
    page.settings.shouldBeEmpty()
    page.repertoires.shouldBeEmpty()
    page.tags.shouldBeEmpty()
  }

  @Test
  fun deletingAUserLeavesTheSharedTablesAlone() = runTest {
    val user = newUser()
    val origin = fresh()
    populate(user, origin, fresh())

    val idBefore =
      PostgresTestDb.dataSource().connection.use { it.resolvePositionIds(listOf(origin)) }[origin]

    store.deleteUser(user)

    // Another user may reference this position, and the shared tables are append only.
    val idAfter =
      PostgresTestDb.dataSource().connection.use { it.resolvePositionIds(listOf(origin)) }[origin]
    idAfter shouldBe idBefore
  }

  @Test fun deletingAUserWithNoRowsIsANoOp() = runTest { store.deleteUser(newUser()) }

  @Test
  fun deletingOneUserDoesNotTouchAnother() = runTest {
    val mine = newUser()
    val theirs = newUser()
    populate(mine, fresh(), fresh())
    populate(theirs, fresh(), fresh())

    store.registerDevice(theirs, DEVICE, DevicePlatform.JVM, afterReset = false, serverNow)

    store.deleteUser(mine)

    val page = store.pull(theirs, DEVICE, null, 100, serverNow)
    page.settings.single().value shouldBe "dark"
    page.repertoires.single().id shouldBe "italian-game"
    page.tags.single().repertoireId shouldBe "italian-game"
  }

  private companion object {
    val DEVICE = DeviceId("44444444-4444-4444-8444-444444444444")
  }
}
