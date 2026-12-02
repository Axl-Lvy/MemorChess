package proj.memorchess.axl.core.data

import androidx.room.Room
import io.kotest.matchers.shouldBe
import java.io.File
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.graph.PreviousAndNextMoves
import proj.memorchess.axl.core.scheduling.CardPhase
import proj.memorchess.axl.core.scheduling.CardStateFactory
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.core.sync.SyncJobStore
import proj.memorchess.axl.test_util.TEST_DEVICE
import proj.memorchess.axl.test_util.TestSettings
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5

/** Room-backed coverage of the `NodeRepertoireTrainable` join and filter logic. */
class TestRoomRepertoireMastery {

  private val database: CustomDatabase = freshDatabase()
  private val manager: DatabaseQueryManager = NonJsLocalDatabaseQueryManager(database)

  private fun freshDatabase(): CustomDatabase {
    val dbFile = File(System.getProperty("java.io.tmpdir"), "room_mastery_${UUID.randomUUID()}.db")
    return getRoomDatabase(
      Room.databaseBuilder<CustomDatabase>(name = dbFile.absolutePath),
      SyncJobStore(TestSettings()),
    )
  }

  @AfterTest
  fun tearDown() {
    database.close()
  }

  @Test
  fun replaceTrainableRepertoiresOverwritesThePreviousMembershipSet() = runTest {
    val position = AFTER_E4
    // TreeStore never writes a trainable row for a position it cannot resolve, so the join against
    // NodeEntity assumes the position exists.
    manager.insertNodes(
      DataNode(
        position,
        PreviousAndNextMoves(),
        CardStateFactory.new(),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )

    manager.replaceTrainableRepertoires(
      position,
      setOf("italian-game", "ruy-lopez"),
      lastReview = null,
    )
    manager.replaceTrainableRepertoires(position, setOf("ruy-lopez"), lastReview = null)
    val snapshots = manager.getRepertoireMasterySnapshots(listOf("italian-game", "ruy-lopez"))

    snapshots.getValue("italian-game") shouldBe RepertoireMasterySnapshot(0, 0, null)
    snapshots.getValue("ruy-lopez") shouldBe RepertoireMasterySnapshot(0, 1, null)
  }

  @Test
  fun getRepertoireMasterySnapshotsCountsSolidPositionsAndTracksTheLatestReview() = runTest {
    val solidPosition = AFTER_E4
    val newPosition = AFTER_E4_E5
    val reviewedAt = Instant.fromEpochSeconds(2_000)
    manager.insertNodes(
      DataNode(
        solidPosition,
        PreviousAndNextMoves(),
        CardStateFactory.new().copy(phase = CardPhase.REVIEW, lastReview = reviewedAt),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
      DataNode(
        newPosition,
        PreviousAndNextMoves(),
        CardStateFactory.new(),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
    manager.replaceTrainableRepertoires(solidPosition, setOf("italian-game"), reviewedAt)
    manager.replaceTrainableRepertoires(newPosition, setOf("italian-game"), lastReview = null)

    val snapshot =
      manager.getRepertoireMasterySnapshots(listOf("italian-game")).getValue("italian-game")

    snapshot shouldBe
      RepertoireMasterySnapshot(solidCount = 1, totalCount = 2, lastReview = reviewedAt)
  }

  @Test
  fun getRepertoireMasterySnapshotsReturnsAZeroSnapshotForARepertoireWithNoTrainablePosition() =
    runTest {
      manager
        .getRepertoireMasterySnapshots(listOf("empty-repertoire"))
        .getValue("empty-repertoire") shouldBe RepertoireMasterySnapshot(0, 0, null)
    }

  @Test
  fun getRepertoireMasterySnapshotsExcludesATrainableRowWhoseOwnPositionWasDeleted() = runTest {
    val position = AFTER_E4
    val reviewedAt = Instant.fromEpochSeconds(2_000)
    manager.insertNodes(
      DataNode(
        position,
        PreviousAndNextMoves(),
        CardStateFactory.new().copy(phase = CardPhase.REVIEW, lastReview = reviewedAt),
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      ),
    )
    manager.replaceTrainableRepertoires(position, setOf("italian-game"), reviewedAt)

    manager.deletePosition(
      position,
      DeviceId("device-a"),
      DeviceSeq(1L),
      Instant.fromEpochSeconds(3_000),
    )

    manager.getRepertoireMasterySnapshots(listOf("italian-game")).getValue("italian-game") shouldBe
      RepertoireMasterySnapshot(0, 0, null)
  }
}
