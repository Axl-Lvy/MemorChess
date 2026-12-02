package proj.memorchess.axl.core.data

/**
 * One page of stored nodes in [PositionKeyCodec.ORDER].
 *
 * @property nextCursor Cursor for the next page, or `null` when this is the last page.
 */
data class NodesPage(val nodes: List<DataNode>, val nextCursor: PositionKey?)
