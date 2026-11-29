package proj.memorchess.axl.core.data.explorer

import kotlin.time.Instant
import proj.memorchess.axl.core.engine.Fen

/** Persistent cache of explorer responses keyed by position and source. Never expires entries. */
interface ExplorerCache {

  /** Looks up the cached entry for [fen] under [source], or `null` when missing. */
  suspend fun get(fen: Fen, source: ExplorerSource): CachedExplorerEntry?

  /** Writes [response] for [fen] under [source], replacing any previous entry. */
  suspend fun put(fen: Fen, source: ExplorerSource, response: LichessExplorerResponse)

  /** Removes every entry. */
  suspend fun eraseAll()
}

/** A cached entry returned by [ExplorerCache.get]. */
data class CachedExplorerEntry(val response: LichessExplorerResponse, val fetchedAt: Instant)

/** The platform's [ExplorerCache] implementation. */
expect fun getPlatformSpecificExplorerCache(): ExplorerCache
