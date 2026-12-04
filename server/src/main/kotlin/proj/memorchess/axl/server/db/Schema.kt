package proj.memorchess.axl.server.db

import javax.sql.DataSource
import org.flywaydb.core.Flyway

/**
 * Brings the database schema to the latest migration. A database created before Flyway is marked as
 * the baseline.
 */
internal fun migrateSchema(dataSource: DataSource) {
  Flyway.configure()
    .dataSource(dataSource)
    .locations("classpath:db/migration")
    .baselineOnMigrate(true)
    .baselineVersion("1")
    .load()
    .migrate()
}
