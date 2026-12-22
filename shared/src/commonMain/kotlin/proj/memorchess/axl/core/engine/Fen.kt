package proj.memorchess.axl.core.engine

import kotlin.jvm.JvmInline
import kotlinx.serialization.Serializable

/** Full 6-part FEN string representing a complete chess position with move counters. */
@JvmInline @Serializable value class Fen(val value: String)
