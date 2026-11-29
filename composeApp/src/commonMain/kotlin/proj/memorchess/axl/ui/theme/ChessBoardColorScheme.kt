package proj.memorchess.axl.ui.theme

import androidx.compose.ui.graphics.Color
import proj.memorchess.axl.core.util.CanDisplayName

/**
 * Available color schemes for the chess board.
 *
 * @property lightSquareColor Light square color.
 * @property darkSquareColor Dark square color.
 * @property displayName The name to display for this color scheme.
 * @property selectedBorderColor The color of the border around selected squares.
 * @property arrowColor The color of the best-move arrow.
 */
enum class ChessBoardColorScheme(
  val lightSquareColor: Color,
  val darkSquareColor: Color,
  val selectedBorderColor: Color,
  val arrowColor: Color,
  override val displayName: String,
) : CanDisplayName {
  KINETIC_DARK(
    lightSquareColor = Color(0xFFD7DDE6),
    darkSquareColor = Color(0xFF3A4150),
    selectedBorderColor = KineticDarkPalette.action,
    arrowColor = KineticDarkPalette.progress.copy(alpha = 0.5f),
    displayName = "Default Dark",
  ),
  KINETIC_LIGHT(
    lightSquareColor = Color(0xFFE5EDF5),
    darkSquareColor = Color(0xFF5E6A82),
    selectedBorderColor = KineticLightPalette.action,
    arrowColor = KineticLightPalette.progress.copy(alpha = 0.5f),
    displayName = "Default Light",
  ),
  GRASS(
    lightSquareColor = Color(0xFFEEEED2),
    darkSquareColor = Color(0xff5e803d),
    selectedBorderColor = Color(0xFFB58863),
    arrowColor = Color(0x80B58863),
    displayName = "Grass",
  ),
  SKY(
    lightSquareColor = Color(0xffbae2f8),
    darkSquareColor = Color(0xFF365E73),
    selectedBorderColor = Color(0xff0336e1),
    arrowColor = Color(0x800336e1),
    displayName = "Sky",
  ),
  KAWAII(
    lightSquareColor = Color(0xFFE8D5E8),
    darkSquareColor = Color(0xFF9F7A9F),
    selectedBorderColor = Color(0xFFB72893),
    arrowColor = Color(0x80B72893),
    displayName = "Kawaii",
  ),
  BLACK_AND_WHITE(
    lightSquareColor = Color(0xFFFFFFFF),
    darkSquareColor = Color(0xFF333333),
    selectedBorderColor = Color(0xFFFFA726),
    arrowColor = Color(0x80FFA726),
    displayName = "Black",
  ),
  WOOD(
    lightSquareColor = Color(0xFFF0D9B5),
    darkSquareColor = Color(0xff75543c),
    selectedBorderColor = Color(0xFFDE9A04),
    arrowColor = Color(0x80DE9A04),
    displayName = "Wood",
  ),
  /** Default board style: violet squares that match the Kinetic palette in either theme. */
  KINETIC_VIOLET(
    lightSquareColor = Color(0xFFD9C9FF),
    darkSquareColor = Color(0xFF6D28D9),
    selectedBorderColor = Color(0xFFB99BFF),
    arrowColor = Color(0x80B4F542),
    displayName = "Violet",
  ),
}
