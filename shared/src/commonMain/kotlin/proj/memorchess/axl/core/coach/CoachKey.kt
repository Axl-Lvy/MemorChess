package proj.memorchess.axl.core.coach

import kotlin.jvm.JvmInline
import kotlin.time.Instant
import kotlinx.serialization.Serializable

/**
 * The personal key an external coach reads training and adds lines with. It opens nothing else.
 * Untrusted input goes through [parseOrNull].
 */
@JvmInline
@Serializable
value class CoachKey(val value: String) {

  override fun toString(): String = "CoachKey(redacted)"

  companion object {

    /** What every key starts with, so a leaked one is easy to recognize. */
    const val PREFIX: String = "mck_"

    private val PATTERN = Regex("^$PREFIX[A-Za-z0-9_-]{43}$")

    /** The key [raw] holds, or `null` when it does not have the shape of one. */
    fun parseOrNull(raw: String): CoachKey? = if (PATTERN.matches(raw)) CoachKey(raw) else null
  }
}

/** Body of `POST /v1/me/coach-key`, the only answer that ever carries the key. */
@Serializable data class CoachKeyCreatedResponse(val key: CoachKey, val createdAt: Instant)

/**
 * Body of `GET /v1/me/coach-key`.
 *
 * @property createdAt When the current key was created, or `null` when the user has none.
 */
@Serializable data class CoachKeyStatusResponse(val createdAt: Instant?)
