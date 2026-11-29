package proj.memorchess.axl.core.pgn

/** Thrown when an import cannot be applied. The graph is left unchanged. */
class PgnImportException(message: String, cause: Throwable? = null) :
  IllegalArgumentException(message, cause)
