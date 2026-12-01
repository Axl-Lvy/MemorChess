package proj.memorchess.axl.core.streak

/** A streak length worth celebrating. */
sealed interface StreakMilestone {

  /** First streak day of a user with no earlier review. */
  data object FirstDay : StreakMilestone

  /** First streak day of a user who reviewed before. */
  data object BackOnIt : StreakMilestone

  /** Second consecutive streak day. */
  data object SecondDay : StreakMilestone

  /** A Fibonacci streak length of at least 3 [days]. */
  data class Streak(val days: Int) : StreakMilestone

  companion object {
    /**
     * The milestone reached by a streak of [length] days, or `null` when [length] is not one.
     * [cardSeenBefore] tells a returning user from a new one on the first day.
     */
    internal fun forStreakLength(length: Int, cardSeenBefore: Boolean): StreakMilestone? =
      when {
        length == 1 -> if (cardSeenBefore) BackOnIt else FirstDay
        length == 2 -> SecondDay
        length >= 3 && isFibonacci(length) -> Streak(length)
        else -> null
      }

    private fun isFibonacci(length: Int): Boolean {
      var previous = 2L
      var current = 3L
      while (current < length) {
        val next = previous + current
        previous = current
        current = next
      }
      return current == length.toLong()
    }
  }
}
