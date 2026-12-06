package proj.memorchess.axl.core.sync

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.time.Instant
import proj.memorchess.axl.core.data.InvalidPositionKeyException
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.TagMarking
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.START

internal class TestSyncCodec {

  private val node =
    NodeSyncRow(
      positionKey = START,
      dueDate = Instant.parse("2026-09-03T10:15:30Z"),
      lastReview = Instant.fromEpochMilliseconds(0),
      firstReview = null,
      stability = 1.5,
      difficulty = 5.0,
      reps = 3,
      lapses = 1,
      phase = "REVIEW",
      step = 0,
      isDeleted = false,
      updatedAt = Instant.parse("2026-09-03T10:15:30Z"),
      originDevice = DeviceId("device-a"),
      deviceSeq = DeviceSeq(0),
    )

  private val edge =
    EdgeSyncRow(
      origin = START,
      destination = AFTER_E4,
      move = "e4",
      marking = MoveMarking.TO_REMEMBER,
      isDeleted = false,
      updatedAt = Instant.fromEpochMilliseconds(1),
      originDevice = DeviceId("device-b"),
      deviceSeq = DeviceSeq(0),
    )

  private val setting =
    SettingSyncRow(
      key = "installedRepertoires",
      value = "london-system-white",
      isDeleted = false,
      updatedAt = Instant.parse("2100-01-01T00:00:00Z"),
      originDevice = DeviceId("device-a"),
      deviceSeq = DeviceSeq(0),
    )

  private val repertoire =
    RepertoireSyncRow(
      id = "italian-game",
      name = "Italian Game",
      color = RepertoireColor.WHITE,
      installedVersion = 3,
      isDeleted = false,
      updatedAt = Instant.fromEpochSeconds(1_000),
      originDevice = DeviceId("device-a"),
      deviceSeq = DeviceSeq(1),
    )

  private val tag =
    EdgeRepertoireTagSyncRow(
      origin = START,
      destination = AFTER_E4,
      repertoireId = "italian-game",
      move = "Nf3",
      marking = MoveMarking.TO_COUNTER,
      isDeleted = false,
      updatedAt = Instant.fromEpochSeconds(1_000),
      originDevice = DeviceId("device-a"),
      deviceSeq = DeviceSeq(1),
    )

  @Test
  fun nodeRoundTrips() {
    val text = SYNC_JSON.encodeToString(node)
    SYNC_JSON.decodeFromString<NodeSyncRow>(text) shouldBe node
  }

  @Test
  fun edgeRoundTrips() {
    val text = SYNC_JSON.encodeToString(edge)
    SYNC_JSON.decodeFromString<EdgeSyncRow>(text) shouldBe edge
  }

  @Test
  fun settingRoundTrips() {
    val text = SYNC_JSON.encodeToString(setting)
    SYNC_JSON.decodeFromString<SettingSyncRow>(text) shouldBe setting
  }

  @Test
  fun tombstoneRoundTrips() {
    val tombstone = edge.copy(isDeleted = true)
    val text = SYNC_JSON.encodeToString(tombstone)
    SYNC_JSON.decodeFromString<EdgeSyncRow>(text) shouldBe tombstone
  }

  @Test
  fun positionKeysEncodeAsBase64() {
    SYNC_JSON.encodeToString(node) shouldContain
      "\"positionKey\":\"${node.positionKey.toBase64()}\""
  }

  @Test
  fun malformedBase64IsRefused() {
    val text = SYNC_JSON.encodeToString(node).replace(node.positionKey.toBase64(), "%%%")

    shouldThrow<InvalidPositionKeyException> { SYNC_JSON.decodeFromString<NodeSyncRow>(text) }
      .message shouldBe "'%%%' is not a valid position key"
  }

  @Test
  fun truncatedBytesAreRefused() {
    val truncated =
      Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
        .encode(PositionKey.START_POSITION.toBytes().copyOf(23))
    val text = SYNC_JSON.encodeToString(node).replace(node.positionKey.toBase64(), truncated)

    shouldThrow<InvalidPositionKeyException> { SYNC_JSON.decodeFromString<NodeSyncRow>(text) }
  }

  @Test
  fun aFenKeyIsRefused() {
    val text = SYNC_JSON.encodeToString(node).replace(node.positionKey.toBase64(), START.toFen())

    shouldThrow<InvalidPositionKeyException> { SYNC_JSON.decodeFromString<NodeSyncRow>(text) }
  }

  @Test
  fun instantsEncodeAsIso8601Strings() {
    SYNC_JSON.encodeToString(node) shouldContain "\"2026-09-03T10:15:30Z\""
  }

  @Test
  fun epochZeroInstantRoundTrips() {
    val row = edge.copy(updatedAt = Instant.fromEpochMilliseconds(0))
    SYNC_JSON.decodeFromString<EdgeSyncRow>(SYNC_JSON.encodeToString(row)) shouldBe row
  }

  @Test
  fun nullOptionalInstantRoundTrips() {
    SYNC_JSON.decodeFromString<NodeSyncRow>(SYNC_JSON.encodeToString(node)).firstReview shouldBe
      null
  }

  @Test
  fun fullPullResponseRoundTrips() {
    val response =
      SyncPullResponse(
        serverTime = Instant.parse("2026-09-03T10:16:00Z"),
        nextCursor = Revision(42L),
        pageToken = "tok-42",
        nodes = listOf(node),
        edges = listOf(edge),
        settings = listOf(setting),
      )
    SYNC_JSON.decodeFromString<SyncPullResponse>(SYNC_JSON.encodeToString(response)) shouldBe
      response
  }

  @Test
  fun emptyPullResponseRoundTripsAndTerminatesPaging() {
    val response =
      SyncPullResponse(
        serverTime = Instant.fromEpochMilliseconds(0),
        nextCursor = null,
        pageToken = "tok-0",
        nodes = emptyList(),
        edges = emptyList(),
        settings = emptyList(),
      )
    val decoded = SYNC_JSON.decodeFromString<SyncPullResponse>(SYNC_JSON.encodeToString(response))
    decoded shouldBe response
    decoded.nextCursor shouldBe null
  }

  @Test
  fun pushRequestAndResponseRoundTrip() {
    val request =
      SyncPushRequest(listOf(node), listOf(edge), listOf(setting), device = DeviceId("device-a"))
    SYNC_JSON.decodeFromString<SyncPushRequest>(SYNC_JSON.encodeToString(request)) shouldBe request

    val response =
      SyncPushResponse(
        serverTime = Instant.fromEpochMilliseconds(1),
        revision = Revision.ZERO,
        rejected =
          listOf(
            RejectedRow(
              kind = "edge",
              id = "origin|destination",
              code = "illegal_move",
              reason = "illegal move",
            ),
          ),
      )
    SYNC_JSON.decodeFromString<SyncPushResponse>(SYNC_JSON.encodeToString(response)) shouldBe
      response
  }

  @Test
  fun repertoireRoundTrips() {
    val text = SYNC_JSON.encodeToString(repertoire)
    SYNC_JSON.decodeFromString<RepertoireSyncRow>(text) shouldBe repertoire
  }

  @Test
  fun aRepertoireColorTravelsAsItsEnumName() {
    val white = SYNC_JSON.encodeToString(repertoire)
    val black = SYNC_JSON.encodeToString(repertoire.copy(color = RepertoireColor.BLACK))
    val mixed = SYNC_JSON.encodeToString(repertoire.copy(color = null))

    white shouldContain """"color":"WHITE""""
    black shouldContain """"color":"BLACK""""
    mixed shouldContain """"color":null"""
    SYNC_JSON.decodeFromString<RepertoireSyncRow>(mixed).color shouldBe null
  }

  @Test
  fun aRepertoireColorThisBuildHasNeverHeardOfDecodesAsMixed() {
    val text =
      SYNC_JSON.encodeToString(repertoire).replace(""""color":"WHITE"""", """"color":"PURPLE"""")

    SYNC_JSON.decodeFromString<RepertoireSyncRow>(text).color shouldBe null
  }

  @Test
  fun edgeRepertoireTagRoundTrips() {
    val text = SYNC_JSON.encodeToString(tag)
    SYNC_JSON.decodeFromString<EdgeRepertoireTagSyncRow>(text) shouldBe tag
  }

  @Test
  fun edgeRepertoireTagWithoutMarkingRoundTrips() {
    val membership = tag.copy(marking = TagMarking.MembershipOnly)
    val text = SYNC_JSON.encodeToString(membership)
    SYNC_JSON.decodeFromString<EdgeRepertoireTagSyncRow>(text) shouldBe membership
  }

  @Test
  fun pushRequestWithRepertoiresAndTagsRoundTrips() {
    val request =
      SyncPushRequest(
        nodes = emptyList(),
        edges = emptyList(),
        settings = emptyList(),
        repertoires = listOf(repertoire),
        tags = listOf(tag),
        device = DeviceId("device-a"),
      )
    SYNC_JSON.decodeFromString<SyncPushRequest>(SYNC_JSON.encodeToString(request)) shouldBe request
  }

  @Test
  fun unknownFieldsAreTolerated() {
    val text =
      """{"origin":"${START.toBase64()}","destination":"${AFTER_E4.toBase64()}","move":"e4","isGood":true,"isDeleted":false,""" +
        """"updatedAt":"2026-09-03T10:15:30Z","originDevice":"device-b","deviceSeq":3,""" +
        """"futureField":7}"""
    SYNC_JSON.decodeFromString<EdgeSyncRow>(text).move shouldBe "e4"
  }

  @Test
  fun anEdgeEncodesItsMarkingAsIsGood() {
    val text = SYNC_JSON.encodeToString(edge)

    text shouldContain """"isGood":true"""
  }

  @Test
  fun anOldClientEdgeDecodes() {
    val text =
      """{"origin":"${START.toBase64()}","destination":"${AFTER_E4.toBase64()}","move":"e4","isGood":false,"isDeleted":false,""" +
        """"updatedAt":"2026-09-03T10:15:30Z","originDevice":"device-b","deviceSeq":3}"""

    SYNC_JSON.decodeFromString<EdgeSyncRow>(text).marking shouldBe MoveMarking.TO_COUNTER
  }

  @Test
  fun anOldTagWithoutIsGoodDecodesAsMembershipOnly() {
    val text =
      """{"origin":"${START.toBase64()}","destination":"${AFTER_E4.toBase64()}","repertoireId":"italian-game","move":"Nf3",""" +
        """"isDeleted":false,"updatedAt":"2026-09-03T10:15:30Z","originDevice":"device-a","deviceSeq":1}"""

    SYNC_JSON.decodeFromString<EdgeRepertoireTagSyncRow>(text).marking shouldBe
      TagMarking.MembershipOnly
  }

  @Test
  fun aTagEncodesItsMarkingAsIsGood() {
    val texts =
      listOf(tag, tag.copy(marking = TagMarking.MembershipOnly)).map {
        SYNC_JSON.encodeToString(it)
      }

    texts[0] shouldContain """"isGood":false"""
    texts[1] shouldContain """"isGood":null"""
  }
}
