package proj.memorchess.axl.core.graph

import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.scheduling.CardState

/** A position to train, with its scheduling state. Holds no edges. */
data class TrainingEntry(val positionKey: PositionKey, val cardState: CardState)
