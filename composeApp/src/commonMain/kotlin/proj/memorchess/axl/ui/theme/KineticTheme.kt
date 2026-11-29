package proj.memorchess.axl.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import proj.memorchess.axl.ui.components.board.LocalPiecePainters
import proj.memorchess.axl.ui.components.board.rememberPiecePainters

/** The active [KineticPalette]. Falls back to the dark palette when no theme wraps the content. */
val LocalKineticPalette = staticCompositionLocalOf { KineticDarkPalette }

/**
 * Provides the Kinetic palette, typography and an M3 [MaterialTheme] derived from them. Prefer
 * [AppTheme] in app code.
 */
@Composable
fun KineticTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
  val palette = if (darkTheme) KineticDarkPalette else KineticLightPalette
  val kineticTypography = kineticTypography()
  val m3Typography = kineticM3Typography(kineticTypography)
  val colorScheme = if (darkTheme) darkColorScheme else lightColorScheme
  val piecePainters = rememberPiecePainters()
  CompositionLocalProvider(
    LocalKineticPalette provides palette,
    LocalKineticTypography provides kineticTypography,
    LocalPiecePainters provides piecePainters,
  ) {
    MaterialTheme(colorScheme = colorScheme, typography = m3Typography, shapes = kineticShapes) {
      content()
    }
  }
}
