package proj.memorchess.axl.core.auth

import com.russhwolf.settings.Settings

/** A wasmJs redirect sign in in progress: its PKCE verifier, CSRF state and return hash. */
internal data class PendingOidcRedirect(
  val state: String,
  val codeVerifier: String,
  val returnHash: String,
)

/**
 * Stores at most one [PendingOidcRedirect] across the page reload. A new [save] overwrites an
 * earlier attempt. Two tabs signing in at once share the record, so the first to finish invalidates
 * the other.
 */
internal class PendingOidcRedirectStore(private val settings: Settings) {

  /** Overwrites any previously stored record. */
  fun save(record: PendingOidcRedirect) {
    settings.putString(KEY_STATE, record.state)
    settings.putString(KEY_VERIFIER, record.codeVerifier)
    settings.putString(KEY_RETURN_HASH, record.returnHash)
  }

  /** The stored record, or `null` if none is stored. */
  fun load(): PendingOidcRedirect? {
    val state = settings.getStringOrNull(KEY_STATE) ?: return null
    val verifier = settings.getStringOrNull(KEY_VERIFIER) ?: return null
    val returnHash = settings.getStringOrNull(KEY_RETURN_HASH) ?: ""
    return PendingOidcRedirect(state, verifier, returnHash)
  }

  /** Removes the stored record, if any. */
  fun clear() {
    settings.remove(KEY_STATE)
    settings.remove(KEY_VERIFIER)
    settings.remove(KEY_RETURN_HASH)
  }

  private companion object {
    const val KEY_STATE = "sync.oidc.pending.state"
    const val KEY_VERIFIER = "sync.oidc.pending.verifier"
    const val KEY_RETURN_HASH = "sync.oidc.pending.return_hash"
  }
}
