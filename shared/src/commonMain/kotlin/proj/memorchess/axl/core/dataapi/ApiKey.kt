package proj.memorchess.axl.core.dataapi

import kotlin.jvm.JvmInline
import kotlin.time.Instant
import kotlinx.serialization.Serializable

/**
 * The personal key a user reads and extends their own synced data with. It opens only the data API.
 * Untrusted input goes through [parseOrNull].
 */
@JvmInline
@Serializable
value class ApiKey(val value: String) {

  override fun toString(): String = "ApiKey(redacted)"

  companion object {

    /** What every key starts with, so a leaked one is easy to recognize. */
    const val PREFIX: String = "mck_"

    private val PATTERN = Regex("^$PREFIX[A-Za-z0-9_-]{43}$")

    /** The key [raw] holds, or `null` when it does not have the shape of one. */
    fun parseOrNull(raw: String): ApiKey? = if (PATTERN.matches(raw)) ApiKey(raw) else null
  }
}

/** Body of `POST /v1/me/api-key`, the only answer that ever carries the key. */
@Serializable data class ApiKeyCreatedResponse(val key: ApiKey, val createdAt: Instant)

/**
 * Body of `GET /v1/me/api-key`.
 *
 * @property createdAt When the current key was created, or `null` when the user has none.
 */
@Serializable data class ApiKeyStatusResponse(val createdAt: Instant?)
