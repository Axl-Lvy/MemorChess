package proj.memorchess.axl.core.data

import androidx.room.Embedded
import androidx.room.Relation
import proj.memorchess.axl.core.graph.PreviousAndNextMoves
import proj.memorchess.axl.core.scheduling.CardPhase
import proj.memorchess.axl.core.scheduling.CardState
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq

/** Entity representing a node with its associated moves. */
data class NodeWithMoves(
  @Embedded val node: NodeEntity,
  @Relation(parentColumn = "positionKey", entityColumn = "destination")
  val previousMoves: List<MoveEntity>,
  @Relation(parentColumn = "positionKey", entityColumn = "origin") val nextMoves: List<MoveEntity>,
) {
  /** Converts to a [DataNode]. */
  fun toStoredNode(): DataNode {
    return DataNode(
      node.positionKey.toPositionKey(),
      PreviousAndNextMoves(
        previousMoves.map { it.toStoredMove() },
        nextMoves.map { it.toStoredMove() },
      ),
      CardState(
        dueDate = node.dueDate,
        lastReview = node.lastReview,
        firstReview = node.firstReview,
        stability = node.stability,
        difficulty = node.difficulty,
        reps = node.reps,
        lapses = node.lapses,
        phase = runCatching { CardPhase.valueOf(node.phase) }.getOrDefault(CardPhase.NEW),
        step = node.step,
      ),
      node.depth,
      node.updatedAt,
      node.isDeleted,
      node.hasMoveToRemember,
      node.createdAt,
      DeviceId(node.originDevice),
      DeviceSeq(node.deviceSeq),
    )
  }

  companion object {
    fun convertToEntity(dataNode: DataNode): NodeWithMoves {
      val card = dataNode.cardState
      return NodeWithMoves(
        NodeEntity(
          positionKey = dataNode.positionKey.toBytes(),
          dueDate = card.dueDate,
          lastReview = card.lastReview,
          firstReview = card.firstReview,
          stability = card.stability,
          difficulty = card.difficulty,
          reps = card.reps,
          lapses = card.lapses,
          phase = card.phase.name,
          step = card.step,
          depth = dataNode.depth,
          hasMoveToRemember =
            dataNode.previousAndNextMoves.nextMoves.values.any {
              it.marking == MoveMarking.TO_REMEMBER
            },
          createdAt = dataNode.createdAt,
          isDeleted = dataNode.isDeleted,
          updatedAt = dataNode.updatedAt,
          originDevice = dataNode.originDevice.value,
          deviceSeq = dataNode.deviceSeq.value,
        ),
        dataNode.previousAndNextMoves.previousMoves.map { MoveEntity.convertToEntity(it.value) },
        dataNode.previousAndNextMoves.nextMoves.map { MoveEntity.convertToEntity(it.value) },
      )
    }
  }
}
