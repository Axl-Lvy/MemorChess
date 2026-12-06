package proj.memorchess.axl.core.engine.evaluation

private const val BYTES_PER_TENTH = 100_000L

/** A byte count rounded to tenths of a megabyte (10^6 bytes) for display. */
@ConsistentCopyVisibility
data class Megabytes private constructor(val whole: Long, val tenths: Int) {
  companion object {
    /** Rounds half up; a non-zero size below 0.05 MB shows as 0.1 MB, never 0.0. */
    fun of(bytes: Long): Megabytes {
      require(bytes >= 0) { "A size cannot be negative: $bytes" }
      val roundedUp = if (bytes % BYTES_PER_TENTH >= BYTES_PER_TENTH / 2) 1 else 0
      val tenths = (bytes / BYTES_PER_TENTH + roundedUp).coerceAtLeast(if (bytes > 0) 1 else 0)
      return Megabytes(tenths / 10, (tenths % 10).toInt())
    }
  }
}
