package proj.memorchess.axl.core.scheduling

/** Lifecycle phase of a card in the FSRS state machine. */
enum class CardPhase {
  /** A card that has never been reviewed. */
  NEW,
  /** A new card working through its sub-day learning steps. */
  LEARNING,
  /** A graduated card on a day grained interval. */
  REVIEW,
  /** A lapsed card working through its sub-day relearning steps. */
  RELEARNING,
}
