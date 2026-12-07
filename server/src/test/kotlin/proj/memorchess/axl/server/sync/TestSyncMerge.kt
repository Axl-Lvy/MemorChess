package proj.memorchess.axl.server.sync

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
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
import proj.memorchess.axl.server.db.inTransaction
import proj.memorchess.axl.testpositions.TestPositions.unused

/** Verifies [SyncStore.mergeInto], [SyncStore.mergeFits] and [SyncStore.liveCounts]. */
internal class TestSyncMerge {

  private val store = SyncStore(PostgresTestDb.dataSource())
  private val now = Instant.fromEpochMilliseconds(1_000_000)

  /** Everything one device was served while catching up. */
  private class Caught(
    val nodes: List<NodeSyncRow>,
    val edges: List<EdgeSyncRow>,
    val settings: List<SettingSyncRow>,
    val repertoires: List<RepertoireSyncRow>,
    val tags: List<EdgeRepertoireTagSyncRow>,
  )

  private suspend fun newUser(): UserId {
    val user = PostgresTestDb.newUserId()
    store.registerDevice(user, WRITER, DevicePlatform.JVM, afterReset = false, now)
    return user
  }

  /** Registers [device] under [user] and pulls everything it is served, page after page. */
  private suspend fun catchUp(user: UserId, device: DeviceId = DeviceId.random()): Caught {
    store.registerDevice(user, device, DevicePlatform.JVM, afterReset = false, now)
    return pullAll(user, device)
  }

  private suspend fun pullAll(user: UserId, device: DeviceId): Caught {
    val nodes = mutableListOf<NodeSyncRow>()
    val edges = mutableListOf<EdgeSyncRow>()
    val settings = mutableListOf<SettingSyncRow>()
    val repertoires = mutableListOf<RepertoireSyncRow>()
    val tags = mutableListOf<EdgeRepertoireTagSyncRow>()
    var ack: String? = null
    repeat(20) {
      val page = store.pull(user, device, ack, 500, now)
      nodes += page.nodes
      edges += page.edges
      settings += page.settings
      repertoires += page.repertoires
      tags += page.tags
      if (page.nextCursor == null) {
        store.pull(user, device, page.pageToken, 500, now)
        return Caught(nodes, edges, settings, repertoires, tags)
      }
      ack = page.pageToken
    }
    error("catch up did not terminate")
  }

  private suspend fun merge(source: UserId, target: UserId, into: SyncStore = store) {
    PostgresTestDb.dataSource().inTransaction(Dispatchers.IO) {
      into.mergeInto(it, source, target)
    }
  }

  private suspend fun push(user: UserId, request: SyncPushRequest, into: SyncStore = store) {
    into.push(user, WRITER, request, now)
  }

  private fun request(
    nodes: List<NodeSyncRow> = emptyList(),
    edges: List<EdgeSyncRow> = emptyList(),
    settings: List<SettingSyncRow> = emptyList(),
    repertoires: List<RepertoireSyncRow> = emptyList(),
    tags: List<EdgeRepertoireTagSyncRow> = emptyList(),
  ) = SyncPushRequest(nodes, edges, settings, repertoires, tags, device = WRITER)

  private fun node(
    key: PositionKey,
    updatedAt: Instant = now,
    reps: Int = 0,
    deleted: Boolean = false,
    origin: DeviceId = WRITER,
  ) =
    NodeSyncRow(
      positionKey = key,
      dueDate = now,
      lastReview = null,
      firstReview = null,
      stability = 1.0,
      difficulty = 1.0,
      reps = reps,
      lapses = 0,
      phase = "NEW",
      step = 0,
      isDeleted = deleted,
      updatedAt = updatedAt,
      originDevice = origin,
      deviceSeq = DeviceSeq(1),
    )

  private fun edge(origin: PositionKey, destination: PositionKey, deleted: Boolean = false) =
    EdgeSyncRow(
      origin = origin,
      destination = destination,
      move = "e4",
      marking = MoveMarking.TO_REMEMBER,
      isDeleted = deleted,
      updatedAt = now,
      originDevice = WRITER,
      deviceSeq = DeviceSeq(1),
    )

  private fun setting(value: String, updatedAt: Instant, origin: DeviceId = WRITER) =
    SettingSyncRow(
      key = "theme",
      value = value,
      isDeleted = false,
      updatedAt = updatedAt,
      originDevice = origin,
      deviceSeq = DeviceSeq(1),
    )

  private fun repertoire(id: String, deleted: Boolean = false) =
    RepertoireSyncRow(
      id = id,
      name = "Italian Game",
      color = RepertoireColor.WHITE,
      isDeleted = deleted,
      updatedAt = now,
      originDevice = WRITER,
      deviceSeq = DeviceSeq(1),
    )

  private fun tag(origin: PositionKey, destination: PositionKey, repertoireId: String) =
    EdgeRepertoireTagSyncRow(
      origin = origin,
      destination = destination,
      repertoireId = repertoireId,
      move = "e4",
      isDeleted = false,
      updatedAt = now,
      originDevice = WRITER,
      deviceSeq = DeviceSeq(1),
    )

  private fun fresh(): PositionKey = unused(1).single()

  @Test
  fun `a source row the target lacks moves to the target`() = runTest {
    val source = newUser()
    val target = newUser()
    val key = fresh()
    push(source, request(nodes = listOf(node(key))))

    merge(source, target)

    catchUp(target).nodes.map { it.positionKey } shouldBe listOf(key)
    catchUp(source).nodes.shouldBeEmpty()
  }

  @Test
  fun `the newer row wins when both accounts hold the same key`() = runTest {
    val source = newUser()
    val target = newUser()
    val key = fresh()
    push(target, request(nodes = listOf(node(key, updatedAt = now - 1.hours, reps = 1))))
    push(
      source,
      request(nodes = listOf(node(key, updatedAt = now, reps = 7, origin = SOURCE_ORIGIN))),
    )

    merge(source, target)

    catchUp(target).nodes.single().reps shouldBe 7
  }

  @Test
  fun `an older source row loses to the target row`() = runTest {
    val source = newUser()
    val target = newUser()
    val key = fresh()
    push(target, request(nodes = listOf(node(key, updatedAt = now, reps = 3))))
    push(
      source,
      request(
        nodes = listOf(node(key, updatedAt = now - 1.hours, reps = 9, origin = SOURCE_ORIGIN)),
      ),
    )

    merge(source, target)

    catchUp(target).nodes.single().reps shouldBe 3
  }

  @Test
  fun `a newer source tombstone deletes a live target row`() = runTest {
    val source = newUser()
    val target = newUser()
    val key = fresh()
    push(target, request(nodes = listOf(node(key, updatedAt = now - 1.hours))))
    push(
      source,
      request(nodes = listOf(node(key, updatedAt = now, deleted = true, origin = SOURCE_ORIGIN))),
    )

    merge(source, target)

    catchUp(target).nodes.single().isDeleted shouldBe true
  }

  @Test
  fun `an older source tombstone loses to a live target row`() = runTest {
    val source = newUser()
    val target = newUser()
    val key = fresh()
    push(target, request(nodes = listOf(node(key, updatedAt = now))))
    push(
      source,
      request(
        nodes =
          listOf(node(key, updatedAt = now - 1.hours, deleted = true, origin = SOURCE_ORIGIN)),
      ),
    )

    merge(source, target)

    catchUp(target).nodes.single().isDeleted shouldBe false
  }

  @Test
  fun `merged rows get revisions above the target cursor`() = runTest {
    val source = newUser()
    val target = newUser()
    val reader = DeviceId.random()
    val targetKey = fresh()
    val sourceKey = fresh()
    push(target, request(nodes = listOf(node(targetKey))))
    push(source, request(nodes = listOf(node(sourceKey))))
    catchUp(target, reader).nodes.map { it.positionKey } shouldBe listOf(targetKey)

    merge(source, target)

    pullAll(target, reader).nodes.map { it.positionKey } shouldBe listOf(sourceKey)
  }

  @Test
  fun `the merge deletes both erase cutoffs and the source devices`() = runTest {
    val source = newUser()
    val target = newUser()
    store.erase(source, WRITER, DeviceSeq(5L), now)
    store.erase(target, WRITER, DeviceSeq(5L), now)

    merge(source, target)

    store.listDevicesForTest(source).shouldBeEmpty()
    val newcomer = DeviceId.random()
    store.registerDevice(target, newcomer, DevicePlatform.JVM, afterReset = false, now)
    val key = fresh()
    store.push(
      target,
      newcomer,
      SyncPushRequest(
        nodes = listOf(node(key, updatedAt = now - 1.minutes)),
        edges = emptyList(),
        settings = emptyList(),
        device = newcomer,
      ),
      now,
    )
    catchUp(target).nodes.single { it.positionKey == key }.isDeleted shouldBe false
  }

  @Test
  fun `the merge refuses past a cap and changes nothing`() = runTest {
    val small = SyncStore(PostgresTestDb.dataSource(), maxNodesPerUser = 3)
    val source = newUser()
    val target = newUser()
    val targetKeys = listOf(fresh(), fresh())
    val sourceKeys = listOf(fresh(), fresh())
    push(target, request(nodes = targetKeys.map { node(it) }), small)
    push(source, request(nodes = sourceKeys.map { node(it) }), small)

    shouldThrow<QuotaExceededException> { merge(source, target, small) }

    catchUp(target).nodes.map { it.positionKey } shouldContainExactlyInAnyOrder targetKeys
    catchUp(source).nodes.map { it.positionKey } shouldContainExactlyInAnyOrder sourceKeys
  }

  @Test
  fun `mergeFits matches the merge refusal`() = runTest {
    val small = SyncStore(PostgresTestDb.dataSource(), maxNodesPerUser = 3)
    val source = newUser()
    val target = newUser()
    val shared = fresh()
    push(target, request(nodes = listOf(node(shared), node(fresh()))), small)
    push(source, request(nodes = listOf(node(shared))), small)
    small.mergeFits(source, target) shouldBe true
    push(source, request(nodes = listOf(node(fresh()), node(fresh()))), small)

    small.mergeFits(source, target) shouldBe false
  }

  @Test
  fun `liveCounts leaves tombstones out`() = runTest {
    val user = newUser()
    val (a, b, c) = Triple(fresh(), fresh(), fresh())
    push(
      user,
      request(
        nodes = listOf(node(a), node(b), node(c, deleted = true)),
        edges = listOf(edge(a, b), edge(b, c, deleted = true)),
        repertoires = listOf(repertoire("italian"), repertoire("french", deleted = true)),
      ),
    )

    store.liveCounts(user) shouldBe LiveCounts(positions = 2, moves = 1, repertoires = 1)
  }

  @Test
  fun `settings merge under last write wins`() = runTest {
    val source = newUser()
    val target = newUser()
    push(target, request(settings = listOf(setting("light", now - 1.hours))))
    push(source, request(settings = listOf(setting("dark", now, origin = SOURCE_ORIGIN))))

    merge(source, target)

    catchUp(target).settings.single().value shouldBe "dark"
  }

  @Test
  fun `tags and repertoires merge`() = runTest {
    val source = newUser()
    val target = newUser()
    val (a, b) = fresh() to fresh()
    push(
      source,
      request(repertoires = listOf(repertoire("italian")), tags = listOf(tag(a, b, "italian"))),
    )

    merge(source, target)

    val caught = catchUp(target)
    caught.repertoires.map { it.id } shouldBe listOf("italian")
    caught.tags.map { it.repertoireId } shouldBe listOf("italian")
  }

  private companion object {
    val WRITER = DeviceId("99999999-9999-4999-8999-999999999999")

    /** Origin of the source rows that conflict, so that time decides and not the sequence. */
    val SOURCE_ORIGIN = DeviceId("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa")
  }
}
