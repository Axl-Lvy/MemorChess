package proj.memorchess.axl.core.data

import androidx.room.Entity
import androidx.room.Index
import kotlin.time.Instant

/**
 * Room entity for the `NodeRepertoireTrainable` projection: a position with a live outgoing move to
 * remember edge tagged [repertoireId]. Derived by [proj.memorchess.axl.core.graph.TreeStore], never
 * synced.
 */
@Entity(
  tableName = "NodeRepertoireTrainableEntity",
  primaryKeys = ["positionKey", "repertoireId"],
  indices = [Index(value = ["repertoireId", "lastReview"])],
)
data class NodeRepertoireTrainableEntity(
  val positionKey: ByteArray,
  val repertoireId: String,
  val lastReview: Instant?,
)
