package proj.memorchess.axl.server.db

import java.sql.Connection
import proj.memorchess.axl.core.data.PositionKey

/**
 * The identity of a move edge as it arrives on the wire.
 *
 * @property move The move in standard algebraic notation, a pure function of the endpoints.
 */
internal data class EdgeIdentity(
  val origin: PositionKey,
  val destination: PositionKey,
  val move: String,
)

/**
 * Interns [keys] into the shared `position` table and returns their ids.
 *
 * Runs inside the caller's transaction. The batch is sorted before insertion so concurrent
 * transactions take locks in one order and cannot deadlock.
 */
internal fun Connection.resolvePositionIds(
  keys: Collection<PositionKey>,
): Map<PositionKey, Long> {
  val distinct = keys.toSortedSet(PositionKey.ORDER)
  if (distinct.isEmpty()) return emptyMap()

  prepareStatement("INSERT INTO position (position_key) VALUES (?) ON CONFLICT DO NOTHING").use {
    statement ->
    for (key in distinct) {
      statement.setBytes(1, key.toBytes())
      statement.addBatch()
    }
    statement.executeBatch()
  }

  val ids = HashMap<PositionKey, Long>(distinct.size)
  prepareStatement("SELECT position_key, id FROM position WHERE position_key = ANY (?)").use {
    statement ->
    statement.setArray(1, createArrayOf("bytea", distinct.map { it.toBytes() }.toTypedArray()))
    statement.executeQuery().use { rows ->
      while (rows.next()) ids[storedKey(rows.getBytes(1))] = rows.getLong(2)
    }
  }
  return ids
}

/**
 * Interns [edges] into the shared `move_edge` table and returns their ids.
 *
 * Sorted for the same lock order as [resolvePositionIds]. `move` is written only on insert, since
 * an existing row's value is authoritative.
 */
internal fun Connection.resolveEdgeIds(edges: Collection<EdgeIdentity>): Map<EdgeIdentity, Long> {
  val distinct =
    edges.toSortedSet(
      compareBy<EdgeIdentity, PositionKey>(PositionKey.ORDER) { it.origin }
        .thenBy(PositionKey.ORDER) { it.destination },
    )
  if (distinct.isEmpty()) return emptyMap()

  val positionIds = resolvePositionIds(distinct.flatMap { listOf(it.origin, it.destination) })

  prepareStatement(
      "INSERT INTO move_edge (origin_id, destination_id, move) VALUES (?, ?, ?) " +
        "ON CONFLICT DO NOTHING",
    )
    .use { statement ->
      for (edge in distinct) {
        statement.setLong(1, positionIds.getValue(edge.origin))
        statement.setLong(2, positionIds.getValue(edge.destination))
        statement.setString(3, edge.move)
        statement.addBatch()
      }
      statement.executeBatch()
    }

  val origins = distinct.map { positionIds.getValue(it.origin) }.toTypedArray()
  val destinations = distinct.map { positionIds.getValue(it.destination) }.toTypedArray()
  val byEndpoints = HashMap<Pair<Long, Long>, Long>(distinct.size)
  prepareStatement(
      "SELECT e.origin_id, e.destination_id, e.id FROM move_edge e " +
        "JOIN unnest(?::bigint[], ?::bigint[]) AS k(o, d) " +
        "ON e.origin_id = k.o AND e.destination_id = k.d",
    )
    .use { statement ->
      statement.setArray(1, createArrayOf("bigint", origins))
      statement.setArray(2, createArrayOf("bigint", destinations))
      statement.executeQuery().use { rows ->
        while (rows.next()) byEndpoints[rows.getLong(1) to rows.getLong(2)] = rows.getLong(3)
      }
    }

  val ids = HashMap<EdgeIdentity, Long>(distinct.size)
  for (edge in distinct) {
    val key = positionIds.getValue(edge.origin) to positionIds.getValue(edge.destination)
    byEndpoints[key]?.let { ids[edge] = it }
  }
  return ids
}

/** The key of [bytes], a position the server stored. */
internal fun storedKey(bytes: ByteArray): PositionKey =
  checkNotNull(PositionKey.fromBytesOrNull(bytes)) { "corrupt position key" }
