package proj.memorchess.axl.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.kotest.matchers.doubles.shouldBeGreaterThanOrEqual
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.floats.shouldBeGreaterThan
import io.kotest.matchers.floats.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlin.math.max
import kotlin.math.min
import kotlin.test.Test

/**
 * Pins the best-move arrow's palette role. The engine suggestion rides `progress`, so it is lime in
 * dark and violet in light, while square selection keeps the interactive `action` role. The
 * user-chosen skins keep their own hues and must not be swept along. The hint outline must reach
 * 3:1 contrast on both squares of every theme, and the previous-move tint must stay translucent.
 */
internal class TestChessBoardColorScheme {

  @Test
  fun kineticDarkArrowUsesProgress() {
    ChessBoardColorScheme.KINETIC_DARK.arrowColor shouldBe
      KineticDarkPalette.progress.copy(alpha = 0.5f)
  }

  @Test
  fun kineticLightArrowUsesProgress() {
    ChessBoardColorScheme.KINETIC_LIGHT.arrowColor shouldBe
      KineticLightPalette.progress.copy(alpha = 0.5f)
  }

  @Test
  fun kineticArrowsKeepHalfAlpha() {
    // `Color.copy` quantises alpha to 8 bits, so half round-trips as 128/255.
    ChessBoardColorScheme.KINETIC_DARK.arrowColor.alpha shouldBe (0.5f plusOrMinus 0.005f)
    ChessBoardColorScheme.KINETIC_LIGHT.arrowColor.alpha shouldBe (0.5f plusOrMinus 0.005f)
  }

  @Test
  fun kineticDarkArrowIsNotTheSelectionColor() {
    ChessBoardColorScheme.KINETIC_DARK.arrowColor shouldNotBe
      ChessBoardColorScheme.KINETIC_DARK.selectedBorderColor
  }

  @Test
  fun nonKineticSchemesKeepTheirOwnArrowHues() {
    ChessBoardColorScheme.GRASS.arrowColor shouldBe Color(0x80B58863)
    ChessBoardColorScheme.SKY.arrowColor shouldBe Color(0x800336E1)
    ChessBoardColorScheme.KAWAII.arrowColor shouldBe Color(0x80B72893)
    ChessBoardColorScheme.BLACK_AND_WHITE.arrowColor shouldBe Color(0x80FFA726)
    ChessBoardColorScheme.WOOD.arrowColor shouldBe Color(0x80DE9A04)
  }

  @Test
  fun violetSchemeUsesLimeArrowOnVioletSquares() {
    ChessBoardColorScheme.KINETIC_VIOLET.arrowColor shouldBe Color(0x80B4F542)
    ChessBoardColorScheme.KINETIC_VIOLET.lightSquareColor shouldBe Color(0xFFD9C9FF)
    ChessBoardColorScheme.KINETIC_VIOLET.darkSquareColor shouldBe Color(0xFF6D28D9)
    ChessBoardColorScheme.KINETIC_VIOLET.selectedBorderColor shouldBe Color(0xFFB99BFF)
  }

  @Test
  fun hintOutlineHasAContrastingRingOnBothSquares() {
    ChessBoardColorScheme.entries.forEach { scheme ->
      val onLight =
        max(
          contrast(scheme.highlightColor, scheme.lightSquareColor),
          contrast(scheme.highlightHaloColor, scheme.lightSquareColor),
        )
      val onDark =
        max(
          contrast(scheme.highlightColor, scheme.darkSquareColor),
          contrast(scheme.highlightHaloColor, scheme.darkSquareColor),
        )

      onLight shouldBeGreaterThanOrEqual MIN_NON_TEXT_CONTRAST
      onDark shouldBeGreaterThanOrEqual MIN_NON_TEXT_CONTRAST
    }
  }

  @Test
  fun hintRingsAreOpaqueAndDistinct() {
    ChessBoardColorScheme.entries.forEach { scheme ->
      scheme.highlightColor.alpha shouldBe 1f
      scheme.highlightHaloColor.alpha shouldBe 1f
      scheme.highlightHaloColor shouldNotBe scheme.highlightColor
      scheme.highlightColor shouldNotBe scheme.selectedBorderColor
    }
  }

  @Test
  fun previousMoveColorIsTranslucentSoPiecesStayReadable() {
    ChessBoardColorScheme.entries.forEach { scheme ->
      scheme.previousMoveColor.alpha shouldBeGreaterThan 0.3f
      scheme.previousMoveColor.alpha shouldBeLessThan 0.7f
    }
  }

  private fun contrast(first: Color, second: Color): Double {
    val lighter = max(first.luminance(), second.luminance())
    val darker = min(first.luminance(), second.luminance())
    return (lighter + 0.05) / (darker + 0.05)
  }

  private companion object {
    const val MIN_NON_TEXT_CONTRAST = 3.0
  }
}
