package proj.memorchess.axl.core.sync

/** Root URL of the production `:server` that native platforms sync against. */
const val PRODUCTION_SYNC_BASE_URL: String = "https://memorchess.axl-lvy.fr"

/**
 * Root URL of the deployed `:server`, serving `/v1/sync` and `/v1/repertoires`. wasmJs derives it
 * from the page origin, so local dev on `:composeApp:wasmJsRun` keeps working.
 */
expect val SYNC_BASE_URL: String
