package proj.memorchess.axl.core.data

/** Lazy process-wide [CustomDatabase], shared by the non-JS query manager and explorer cache. */
internal val customDatabase: CustomDatabase by lazy { getRoomDatabase(databaseBuilder()) }
