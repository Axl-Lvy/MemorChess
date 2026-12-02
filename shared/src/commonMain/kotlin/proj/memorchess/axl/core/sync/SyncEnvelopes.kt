package proj.memorchess.axl.core.sync

import kotlin.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The JSON configuration both sides of the protocol must use. Unknown keys are ignored so a newer
 * peer can add fields, and defaults are encoded so every field is present on the wire.
 */
val SYNC_JSON: Json = Json {
  ignoreUnknownKeys = true
  encodeDefaults = true
}

/**
 * One bounded page of rows the caller has not seen.
 *
 * @property serverTime The server's clock at the moment of the response, so a client can detect its
 *   own skew.
 * @property nextCursor Revision the server withheld rows above, or `null` when no table filled its
 *   page. Diagnostic only: the caller's position is kept server side.
 * @property pageToken Opaque token the caller sends back as `ack` on its next pull, once these rows
 *   are written locally.
 */
@Serializable
data class SyncPullResponse(
  val serverTime: Instant,
  val nextCursor: Revision?,
  val pageToken: String,
  val nodes: List<NodeSyncRow>,
  val edges: List<EdgeSyncRow>,
  val settings: List<SettingSyncRow>,
  val repertoires: List<RepertoireSyncRow> = emptyList(),
  val tags: List<EdgeRepertoireTagSyncRow> = emptyList(),
)

/**
 * A batch of locally changed rows, sent in one request.
 *
 * @property device The pushing device's origin id. It has no default, so a push can never omit it
 *   and silently fail to sync.
 */
@Serializable
data class SyncPushRequest(
  val nodes: List<NodeSyncRow>,
  val edges: List<EdgeSyncRow>,
  val settings: List<SettingSyncRow>,
  val repertoires: List<RepertoireSyncRow> = emptyList(),
  val tags: List<EdgeRepertoireTagSyncRow> = emptyList(),
  val device: DeviceId,
)

/**
 * The outcome of a push. Refused rows are surfaced to the client rather than retried forever.
 *
 * @property revision Highest revision the server assigned while applying this batch.
 */
@Serializable
data class SyncPushResponse(
  val serverTime: Instant,
  val revision: Revision,
  val rejected: List<RejectedRow>,
)

/**
 * One refused row. Clients branch on [code], never on [reason].
 *
 * @property kind Resource name: `node`, `edge`, `setting`, `repertoire` or `tag`.
 * @property code Machine readable cause, one of [RejectionCode].
 * @property reason Human readable explanation, safe to log and to show.
 */
@Serializable
data class RejectedRow(
  val kind: String,
  val id: String,
  val code: String,
  val reason: String,
)

/**
 * Causes a row can be refused for. Plain strings rather than an enum, so an older client survives a
 * code it has never heard of.
 */
object RejectionCode {

  /**
   * The row's [SyncRow.updatedAt] is further ahead of server time than [SYNC_SKEW_TOLERANCE]. The
   * client re-stamps against the response's `serverTime` and retries.
   */
  const val CLOCK_TOO_FAR_AHEAD: String = "clock_too_far_ahead"

  /**
   * A position key of the row is not
   * [canonical][proj.memorchess.axl.core.data.PositionKey.isCanonical]. The row is dropped, not
   * retried.
   */
  const val INVALID_POSITION_KEY: String = "invalid_position_key"
}
