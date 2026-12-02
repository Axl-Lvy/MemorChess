package proj.memorchess.axl.core.data

/** The key these stored bytes hold. Throws [IllegalStateException] when the bytes are corrupt. */
internal fun ByteArray.toPositionKey(): PositionKey =
  checkNotNull(PositionKey.fromBytesOrNull(this)) { "corrupt position key" }
