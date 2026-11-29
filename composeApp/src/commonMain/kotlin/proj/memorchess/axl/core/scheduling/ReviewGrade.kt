package proj.memorchess.axl.core.scheduling

/** The user's assessment of one review, using the four FSRS rating buckets. */
enum class ReviewGrade(val value: Int) {
  /** The card was forgotten. */
  AGAIN(1),
  /** The card was recalled with difficulty. */
  HARD(2),
  /** The card was recalled correctly. */
  GOOD(3),
  /** The card was recalled effortlessly. */
  EASY(4),
}
