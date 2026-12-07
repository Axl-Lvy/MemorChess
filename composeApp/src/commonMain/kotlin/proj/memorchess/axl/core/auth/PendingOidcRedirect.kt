package proj.memorchess.axl.core.auth

import com.russhwolf.settings.Settings

/** Whether a redirect signs the device in or links a login to the account it is signed in to. */
internal enum class OidcRedirectPurpose(val stored: String) {
  SIGN_IN("sign_in"),
  LINK("link"),
}

/** A wasmJs redirect sign in in progress: its PKCE verifier, CSRF state and return hash. */
internal data class PendingOidcRedirect(
  val state: String,
  val codeVerifier: String,
  val returnHash: String,
  val purpose: OidcRedirectPurpose = OidcRedirectPurpose.SIGN_IN,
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
    settings.putString(KEY_PURPOSE, record.purpose.stored)
  }

  /** The stored record, or `null` if none is stored. */
  fun load(): PendingOidcRedirect? {
    val state = settings.getStringOrNull(KEY_STATE) ?: return null
    val verifier = settings.getStringOrNull(KEY_VERIFIER) ?: return null
    val returnHash = settings.getStringOrNull(KEY_RETURN_HASH) ?: ""
    // A record saved before links existed has no purpose: it was a sign-in.
    val purpose =
      OidcRedirectPurpose.entries.firstOrNull { it.stored == settings.getStringOrNull(KEY_PURPOSE) }
        ?: OidcRedirectPurpose.SIGN_IN
    return PendingOidcRedirect(state, verifier, returnHash, purpose)
  }

  /** Removes the stored record, if any. */
  fun clear() {
    settings.remove(KEY_STATE)
    settings.remove(KEY_VERIFIER)
    settings.remove(KEY_RETURN_HASH)
    settings.remove(KEY_PURPOSE)
  }

  private companion object {
    const val KEY_STATE = "sync.oidc.pending.state"
    const val KEY_VERIFIER = "sync.oidc.pending.verifier"
    const val KEY_RETURN_HASH = "sync.oidc.pending.return_hash"
    const val KEY_PURPOSE = "sync.oidc.pending.purpose"
  }
}
