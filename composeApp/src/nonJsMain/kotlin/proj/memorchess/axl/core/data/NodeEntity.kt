package proj.memorchess.axl.core.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlin.time.Instant
import proj.memorchess.axl.core.date.DateUtil
import proj.memorchess.axl.core.scheduling.CardPhase

/**
 * Entity for a [DataNode] stored in the database. Scheduling fields follow the active
 * [proj.memorchess.axl.core.scheduling.SchedulingAlgorithm].
 *
 * @property lastReview `null` for a brand new card.
 * @property firstReview `null` for a never reviewed card.
 * @property stability FSRS stability in days.
 * @property hasMoveToRemember Derived by [proj.memorchess.axl.core.graph.TreeStore]: some live
 *   outgoing edge is marked to remember.
 * @property createdAt Derived by [proj.memorchess.axl.core.graph.TreeStore]: the new-card tiebreak
 *   after [depth].
 */
@Entity(
  tableName = "NodeEntity",
  indices =
    [
      Index(value = ["isDeleted"]),
      Index(value = ["updatedAt"]),
      Index(value = ["firstReview"]),
      Index(value = ["lastReview"]),
      Index(value = ["hasMoveToRemember", "phase", "dueDate", "depth", "createdAt"]),
      Index(value = ["hasMoveToRemember", "phase", "dueDate"]),
    ],
)
data class NodeEntity(
  @PrimaryKey(autoGenerate = false) val positionKey: ByteArray,
  val dueDate: Instant = DateUtil.now(),
  val lastReview: Instant? = null,
  val firstReview: Instant? = null,
  val stability: Double = 0.0,
  val difficulty: Double = 0.0,
  val reps: Int = 0,
  val lapses: Int = 0,
  val phase: String = CardPhase.NEW.name,
  val step: Int = 0,
  val depth: Int,
  val hasMoveToRemember: Boolean = false,
  val createdAt: Instant = DateUtil.now(),
  val isDeleted: Boolean = false,
  val updatedAt: Instant = DateUtil.now(),
  val originDevice: String,
  val deviceSeq: Long,
)
