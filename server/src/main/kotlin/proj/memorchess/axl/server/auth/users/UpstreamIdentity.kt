package proj.memorchess.axl.server.auth.users

/**
 * An identity provider the issuer sends users to. [wireName] is its path segment and stored name.
 */
internal enum class UpstreamProvider(val wireName: String) {
  LICHESS("lichess"),
  GOOGLE("google"),
  GITHUB("github");

  companion object {
    /** The provider named [name], or `null` when no provider has that name. */
    fun fromWireName(name: String): UpstreamProvider? = entries.firstOrNull { it.wireName == name }
  }
}

/** Id of a user at an upstream provider, unique only within that provider. */
@JvmInline internal value class UpstreamUserId(val value: String)

/** A normalized email address: trimmed and lowercase. */
@JvmInline
internal value class Email private constructor(val value: String) {
  override fun toString(): String = "Email(redacted)"

  companion object {
    /** [raw] trimmed and lowercased, or `null` when it is blank or has no `@`. */
    fun parse(raw: String): Email? =
      raw.trim().lowercase().takeIf { it.isNotEmpty() && '@' in it }?.let(::Email)
  }
}

/** An email as an upstream reported it: only a [Verified] one links logins. */
internal sealed interface UpstreamEmail {
  /** The address. */
  val email: Email

  /** The upstream confirmed that the user owns [email]. */
  data class Verified(override val email: Email) : UpstreamEmail

  /** The upstream did not confirm [email]. */
  data class Unverified(override val email: Email) : UpstreamEmail
}

/** Who signed in at an upstream provider. */
internal data class UpstreamIdentity(
  val provider: UpstreamProvider,
  val upstreamId: UpstreamUserId,
  val email: UpstreamEmail?,
  val displayName: String?,
)

/** One login of an account, as the account settings list it. */
internal data class LinkedSignIn(val provider: UpstreamProvider, val name: String?)
