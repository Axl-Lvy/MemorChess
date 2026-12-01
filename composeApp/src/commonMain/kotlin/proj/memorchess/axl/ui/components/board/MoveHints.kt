package proj.memorchess.axl.ui.components.board

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import proj.memorchess.axl.core.engine.BoardLocation
import proj.memorchess.axl.ui.theme.ChessBoardColorScheme

private const val DOT_RADIUS_FRACTION = 0.16f
private const val DOT_OUTLINE_FRACTION = 0.03f
private const val RING_RADIUS_FRACTION = 0.42f
private const val RING_WIDTH_FRACTION = 0.08f
private const val RING_HALO_FRACTION = 0.03f

/** Fills the origin and destination squares of the last move with the theme's tint. */
internal fun DrawScope.drawLastMove(state: BoardGridState, colors: ChessBoardColorScheme) {
  val lastMove = state.lastMove ?: return
  val tileSize = size.width / 8f
  for (square in listOf(lastMove.from, lastMove.to)) {
    drawRect(
      color = colors.previousMoveColor,
      topLeft = topLeftOf(square, state.inverted, tileSize),
      size = Size(tileSize, tileSize),
    )
  }
}

/** Marks each legal destination of the selected piece with a dot, or a ring when it captures. */
internal fun DrawScope.drawLegalMoveHints(state: BoardGridState, colors: ChessBoardColorScheme) {
  val targets = state.legalTargets
  if (targets.isEmpty()) return
  val captures = state.captureTargets
  val tileSize = size.width / 8f
  for (square in targets) {
    val center = topLeftOf(square, state.inverted, tileSize) + Offset(tileSize / 2f, tileSize / 2f)
    if (square in captures) drawCaptureRing(center, tileSize, colors)
    else drawDot(center, tileSize, colors)
  }
}

private fun DrawScope.drawDot(center: Offset, tileSize: Float, colors: ChessBoardColorScheme) {
  val radius = tileSize * DOT_RADIUS_FRACTION
  drawCircle(color = colors.highlightColor, radius = radius, center = center)
  drawCircle(
    color = colors.highlightHaloColor,
    radius = radius,
    center = center,
    style = Stroke(tileSize * DOT_OUTLINE_FRACTION),
  )
}

private fun DrawScope.drawCaptureRing(
  center: Offset,
  tileSize: Float,
  colors: ChessBoardColorScheme,
) {
  val width = tileSize * RING_WIDTH_FRACTION
  val radius = tileSize * RING_RADIUS_FRACTION
  drawCircle(
    color = colors.highlightColor,
    radius = radius,
    center = center,
    style = Stroke(width),
  )
  val haloWidth = tileSize * RING_HALO_FRACTION
  drawCircle(
    color = colors.highlightHaloColor,
    radius = radius - (width + haloWidth) / 2f,
    center = center,
    style = Stroke(haloWidth),
  )
}

private fun topLeftOf(square: BoardLocation, inverted: Boolean, tileSize: Float): Offset {
  val column = if (inverted) 7 - square.col else square.col
  val line = if (inverted) square.row else 7 - square.row
  return Offset(column * tileSize, line * tileSize)
}
