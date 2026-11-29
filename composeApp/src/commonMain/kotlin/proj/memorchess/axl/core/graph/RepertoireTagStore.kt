package proj.memorchess.axl.core.graph

import proj.memorchess.axl.core.data.DataEdgeRepertoireTag
import proj.memorchess.axl.core.data.DataRepertoire
import proj.memorchess.axl.core.data.DatabaseQueryManager
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.RepertoireMasterySnapshot
import proj.memorchess.axl.core.data.TaggedEdge
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.core.date.DateUtil
import proj.memorchess.axl.core.sync.DeviceIdentity

/**
 * Repertoire registry and the tags that assign edges to repertoires.
 *
 * A repertoire is a set of tags over shared edges, not a copy of the graph.
 *
 * @param trainable Recomputed after a tag write, so a tag on a live good edge takes effect at once.
 * @param notifyDirty Called after every write that queues an outbox entry.
 */
class RepertoireTagStore(
  private val database: DatabaseQueryManager,
  private val deviceIdentity: DeviceIdentity,
  private val trainable: TrainableProjection,
  private val notifyDirty: () -> Unit = {},
) {

  /** Every registered repertoire. */
  suspend fun repertoires(): List<DataRepertoire> = database.getRepertoires()

  /** Mastery snapshot per registered repertoire. */
  suspend fun masterySnapshots(): Map<String, RepertoireMasterySnapshot> =
    database.getRepertoireMasterySnapshots(database.getRepertoires().map { it.id })

  /** The registry row of [id], or `null` when missing or deleted. */
  suspend fun repertoire(id: String): DataRepertoire? = database.getRepertoire(id)

  /**
   * Registers or overwrites the repertoire [id]. Queues its own outbox entry.
   *
   * @throws IllegalArgumentException if [id] is blank or contains a comma.
   */
  suspend fun register(
    id: String,
    name: String,
    color: RepertoireColor?,
    installedVersion: Int? = null,
  ) {
    require(id.isNotBlank()) { "Repertoire id must not be blank" }
    require(',' !in id) { "Repertoire id must not contain ',': $id" }
    database.insertRepertoire(
      DataRepertoire(
        id = id,
        name = name,
        color = color,
        installedVersion = installedVersion,
        updatedAt = DateUtil.now(),
        originDevice = deviceIdentity.originDevice.value,
        deviceSeq = deviceIdentity.nextDeviceSeq(),
      ),
    )
    notifyDirty()
  }

  /**
   * Registers [newId] and tags it with every edge [sourceId] holds. Only tag rows are duplicated.
   *
   * @throws IllegalArgumentException if [newId] is blank or contains a comma.
   */
  suspend fun fork(sourceId: String, newId: String, newName: String, color: RepertoireColor?) {
    register(newId, newName, color)
    for (edge in edgesTaggedWith(sourceId)) {
      tag(edge.origin, edge.destination, newId)
    }
  }

  /**
   * The marking of each live tag on the edge, keyed by repertoire id: the author's marking for an
   * installed repertoire, `null` for a membership only tag.
   */
  suspend fun markings(origin: PositionKey, destination: PositionKey): Map<String, Boolean?> =
    database.getTags(origin, destination).associate { it.repertoireId to it.isGood }

  /** Every repertoire the live edge from [origin] to [destination] is tagged with. */
  suspend fun tagsFor(origin: PositionKey, destination: PositionKey): Set<String> =
    database.getTags(origin, destination).map { it.repertoireId }.toSet()

  /** Every live edge tagged with [repertoireId]. */
  suspend fun edgesTaggedWith(repertoireId: String): List<TaggedEdge> =
    database.edgesTaggedWith(repertoireId)

  /**
   * Adds [repertoireId] to the tags of the edge [origin] to [destination]. Idempotent. The tag is
   * membership only and does not hold the move, but re-tagging a move the repertoire already holds
   * keeps its marking. Recomputes [origin]'s trainable rows and queues its own outbox entry.
   *
   * Callers decide when to call it: `LinesExplorer` only for a new edge in a scoped session,
   * `PgnImporter` for every edge an import describes.
   *
   * @throws IllegalStateException if no move from [origin] to [destination] is stored.
   */
  suspend fun tag(origin: PositionKey, destination: PositionKey, repertoireId: String) {
    val move =
      checkNotNull(storedMove(origin, destination)) {
        "Cannot tag the unknown move from $origin to $destination"
      }
    database.insertTag(
      DataEdgeRepertoireTag(
        origin = origin,
        destination = destination,
        repertoireId = repertoireId,
        move = move,
        isGood =
          database
            .getTags(origin, destination)
            .firstOrNull { it.repertoireId == repertoireId }
            ?.isGood,
        updatedAt = DateUtil.now(),
        originDevice = deviceIdentity.originDevice.value,
        deviceSeq = deviceIdentity.nextDeviceSeq(),
      ),
    )
    trainable.recompute(origin)
    notifyDirty()
  }

  /** Tags [move] with [repertoireId] and the author's [isGood], making it a holder. */
  internal suspend fun tagInstalled(
    origin: PositionKey,
    destination: PositionKey,
    repertoireId: String,
    move: String,
    isGood: Boolean,
  ) {
    database.insertTag(
      DataEdgeRepertoireTag(
        origin = origin,
        destination = destination,
        repertoireId = repertoireId,
        move = move,
        isGood = isGood,
        updatedAt = DateUtil.now(),
        originDevice = deviceIdentity.originDevice.value,
        deviceSeq = deviceIdentity.nextDeviceSeq(),
      ),
    )
    notifyDirty()
  }

  /** Tombstones the registry row [live]. Queues its own outbox entry. */
  internal suspend fun unregister(live: DataRepertoire) {
    database.insertRepertoire(
      live.copy(
        isDeleted = true,
        updatedAt = DateUtil.now(),
        originDevice = deviceIdentity.originDevice.value,
        deviceSeq = deviceIdentity.nextDeviceSeq(),
      ),
    )
    notifyDirty()
  }

  /** Tombstones the tag of [repertoireId] on the edge, if any. */
  internal suspend fun untag(origin: PositionKey, destination: PositionKey, repertoireId: String) {
    for (live in database.getTags(origin, destination)) {
      if (live.repertoireId != repertoireId) continue
      database.insertTag(
        live.copy(
          isDeleted = true,
          updatedAt = DateUtil.now(),
          originDevice = deviceIdentity.originDevice.value,
          deviceSeq = deviceIdentity.nextDeviceSeq(),
        ),
      )
    }
  }

  /** Tombstones every live tag on the edge from [origin] to [destination]. */
  internal suspend fun tombstoneTags(origin: PositionKey, destination: PositionKey) {
    for (live in database.getTags(origin, destination)) {
      database.insertTag(
        live.copy(
          isDeleted = true,
          updatedAt = DateUtil.now(),
          originDevice = deviceIdentity.originDevice.value,
          deviceSeq = deviceIdentity.nextDeviceSeq(),
        ),
      )
    }
  }

  /** SAN of the stored move from [origin] to [destination], preferring a live one. */
  private suspend fun storedMove(origin: PositionKey, destination: PositionKey): String? {
    val candidates =
      database
        .getPositionIncludingDeleted(origin)
        ?.previousAndNextMoves
        ?.nextMoves
        ?.values
        ?.filter { it.destination == destination }
        .orEmpty()
    return (candidates.firstOrNull { !it.isDeleted } ?: candidates.firstOrNull())?.move
  }
}
