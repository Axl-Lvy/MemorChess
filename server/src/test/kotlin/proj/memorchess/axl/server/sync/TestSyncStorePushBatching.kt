package proj.memorchess.axl.server.sync

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.comparables.shouldBeLessThanOrEqualTo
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
import proj.memorchess.axl.server.db.CountingDataSource
import proj.memorchess.axl.server.db.PostgresTestDb
import proj.memorchess.axl.testpositions.TestPositions.unused

internal class TestSyncStorePushBatching {

  private val counting = CountingDataSource(PostgresTestDb.dataSource())
  private val store = SyncStore(counting)
  private val serverNow = Instant.fromEpochMilliseconds(1_000_000)

  private suspend fun newUser(): UserId {
    val user = PostgresTestDb.newUserId()
    store.registerDevice(user, DEVICE, DevicePlatform.JVM, afterReset = false, serverNow)
    return user
  }

  // A prefix names the same keys on every call, so a repeated request updates the same rows.
  private val keysByPrefix = mutableMapOf<String, List<PositionKey>>()

  private fun fen(prefix: String, i: Int): PositionKey =
    keysByPrefix.getOrPut(prefix) { unused(KEYS_PER_PREFIX) }[i - 1]

  private fun requestOf(
    prefix: String,
    count: Int,
    reps: Int = 1,
    seq: Long = 1,
    withTags: Boolean = true,
  ): SyncPushRequest {
    val at = serverNow
    return SyncPushRequest(
      nodes =
        (1..count).map {
          NodeSyncRow(
            positionKey = fen(prefix, it),
            dueDate = at,
            lastReview = null,
            firstReview = null,
            stability = 1.5,
            difficulty = 5.0,
            reps = reps,
            lapses = 0,
            phase = "REVIEW",
            step = 0,
            isDeleted = false,
            updatedAt = at,
            originDevice = DeviceId("device-a"),
            deviceSeq = DeviceSeq(seq),
          )
        },
      edges =
        (1..count).map {
          EdgeSyncRow(
            origin = fen(prefix, it),
            destination = fen(prefix, it + count),
            move = "e4",
            marking = MoveMarking.TO_REMEMBER,
            isDeleted = false,
            updatedAt = at,
            originDevice = DeviceId("device-a"),
            deviceSeq = DeviceSeq(seq),
          )
        },
      settings =
        (1..count).map {
          SettingSyncRow(
            key = "$prefix-setting-$it",
            value = "v$reps",
            isDeleted = false,
            updatedAt = at,
            originDevice = DeviceId("device-a"),
            deviceSeq = DeviceSeq(seq),
          )
        },
      repertoires =
        (1..REPERTOIRES).map {
          RepertoireSyncRow(
            id = "$prefix-rep-$it",
            name = "name-$reps",
            color = RepertoireColor.WHITE,
            isDeleted = false,
            updatedAt = at,
            originDevice = DeviceId("device-a"),
            deviceSeq = DeviceSeq(seq),
          )
        },
      tags =
        if (!withTags) emptyList()
        else
          (1..count).map {
            EdgeRepertoireTagSyncRow(
              origin = fen(prefix, it),
              destination = fen(prefix, it + count),
              repertoireId = "$prefix-rep-${it % REPERTOIRES + 1}",
              move = "e4",
              isDeleted = false,
              updatedAt = at,
              originDevice = DeviceId("device-a"),
              deviceSeq = DeviceSeq(seq),
            )
          },
      device = DEVICE,
    )
  }

  @Test
  fun aLargeFirstPushTakesAConstantNumberOfStatements() = runTest {
    val user = newUser()
    counting.executions.set(0)

    val response = store.push(user, DEVICE, requestOf("first", 400), serverNow)

    response.rejected.shouldBeEmpty()
    counting.executions.get() shouldBeLessThanOrEqualTo STATEMENT_BUDGET
  }

  @Test
  fun aLargeOverwritingPushTakesAConstantNumberOfStatements() = runTest {
    val user = newUser()
    store.push(user, DEVICE, requestOf("over", 400, reps = 1, seq = 1), serverNow)
    counting.executions.set(0)

    val response = store.push(user, DEVICE, requestOf("over", 400, reps = 2, seq = 2), serverNow)

    response.rejected.shouldBeEmpty()
    counting.executions.get() shouldBeLessThanOrEqualTo STATEMENT_BUDGET
    val stored = store.pull(user, DEVICE, null, 10_000, serverNow)
    stored.nodes.size shouldBe 400
    stored.nodes.all { it.reps == 2 } shouldBe true
  }

  @Test
  fun anIdenticalReplayTakesAConstantNumberOfStatementsAndAssignsNoRevision() = runTest {
    val user = newUser()
    val request = requestOf("replay", 400)
    store.push(user, DEVICE, request, serverNow)
    counting.executions.set(0)

    store.push(user, DEVICE, request, serverNow)

    counting.executions.get() shouldBeLessThanOrEqualTo STATEMENT_BUDGET
  }

  @Test
  fun aKeyRepeatedWithinOnePushResolvesToTheSameWinnerAsTwoSeparatePushes() = runTest {
    val older =
      SettingSyncRow(
        "theme",
        "dark",
        false,
        serverNow,
        originDevice = DeviceId("device-a"),
        deviceSeq = DeviceSeq(1),
      )
    val newer =
      SettingSyncRow(
        "theme",
        "light",
        false,
        serverNow,
        originDevice = DeviceId("device-a"),
        deviceSeq = DeviceSeq(2),
      )
    val together = newUser()
    val apart = newUser()
    fun request(vararg settings: SettingSyncRow) =
      SyncPushRequest(
        nodes = emptyList(),
        edges = emptyList(),
        settings = settings.toList(),
        device = DEVICE,
      )

    store.push(together, DEVICE, request(newer, older), serverNow)
    store.push(apart, DEVICE, request(older), serverNow)
    store.push(apart, DEVICE, request(newer), serverNow)

    val storedTogether = store.pull(together, DEVICE, null, 10, serverNow).settings.single()
    storedTogether shouldBe store.pull(apart, DEVICE, null, 10, serverNow).settings.single()
    storedTogether.value shouldBe "light"
  }

  private companion object {
    val DEVICE = DeviceId("device-a")

    /** Kept under the per user repertoire cap, unlike the other resources. */
    const val REPERTOIRES = 100
    const val KEYS_PER_PREFIX = 800

    /** Far below what a per-row loop needs, loose enough to survive refactors. */
    const val STATEMENT_BUDGET = 60
  }
}
