package proj.memorchess.axl.server.db

import javax.sql.DataSource

/** Anchor for locating `schema.sql` on the classpath. */
private object SchemaResource

/**
 * Applies `schema.sql` on every boot. The script is idempotent, guarded by `IF NOT EXISTS`.
 *
 * There is no migration tool until real user data exists.
 *
 * @throws IllegalStateException when the resource is missing from the jar.
 */
internal fun applySchema(dataSource: DataSource) {
  val sql =
    checkNotNull(SchemaResource::class.java.getResourceAsStream("/schema.sql")) {
        "schema.sql is missing from the server resources"
      }
      .bufferedReader()
      .use { it.readText() }
  dataSource.connection.use { connection ->
    connection.createStatement().use { statement -> statement.execute(sql) }
  }
}
