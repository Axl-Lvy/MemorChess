package proj.memorchess.axl.core.config

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import proj.memorchess.axl.core.util.CanDisplayName

/** How fast a piece slides to its destination square when a move is played on the board. */
enum class MoveAnimationSpeed(val duration: Duration) : CanDisplayName {
  NONE(Duration.ZERO),
  FAST(200.milliseconds),
  NORMAL(500.milliseconds);

  override val displayName: String = name
}
