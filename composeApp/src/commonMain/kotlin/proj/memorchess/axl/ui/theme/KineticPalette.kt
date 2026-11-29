package proj.memorchess.axl.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * Kinetic design tokens for one theme: [KineticDarkPalette] or [KineticLightPalette]. `action`,
 * `streak` and `destructive` keep their hue across themes, while `progress` is lime in dark and
 * violet in light.
 *
 * Deliberate collisions: in light, `progress` shares `action`'s violet. `streak` and `destructive`
 * share one pink per theme and are told apart by context.
 */
@Immutable
data class KineticPalette(
  // Surface ladder
  val bg: Color,
  val bg2: Color,
  val panel: Color,
  val panel2: Color,
  val panel3: Color,

  // Lines
  val line: Color,
  val lineBright: Color,

  // Ink (text) ladder
  val ink: Color,
  val ink2: Color,
  val ink3: Color,
  val ink4: Color,

  // Primary interactive role.
  val action: Color,
  val actionText: Color,
  val actionGlow: Color,
  val actionDim: Color,
  val actionSoft: Color,
  val onAction: Color,

  // Completion and success role.
  val progress: Color,
  val progressText: Color,
  val progressGlow: Color,
  val progressDim: Color,
  val progressSoft: Color,
  val onProgress: Color,

  // Secondary highlight role.
  val streak: Color,
  val streakText: Color,
  val streakGlow: Color,
  /** Border tone of the streak container, mirroring [destructiveDim]. */
  val streakDim: Color,
  /** Hard bottom edge of a streak container, darker than its fill in both themes. */
  val streakEdge: Color,
  val streakSoft: Color,
  val onStreak: Color,

  // Dangerous action role.
  val destructive: Color,
  val destructiveText: Color,
  val destructiveGlow: Color,
  /**
   * Border tone of the danger container, not its fill ([destructiveSoft]). It is stroked straight
   * onto a panel, so it must stay at least as visible there as [line].
   */
  val destructiveDim: Color,
  val destructiveSoft: Color,
  val onDestructive: Color,

  // Board squares (Kinetic-aligned defaults)
  val sqLight: Color,
  val sqDark: Color,

  /** True when this palette describes the light theme. Used by shadow helpers and a few visuals. */
  val isLight: Boolean,
)

/** Dark Kinetic palette — primary mode of the app. */
val KineticDarkPalette =
  KineticPalette(
    bg = Color(0xFF120A22),
    bg2 = Color(0xFF1A1030),
    panel = Color(0xFF1E1338),
    panel2 = Color(0xFF271A45),
    panel3 = Color(0xFF2E1D52),
    line = Color(0xFF2E1D52),
    lineBright = Color(0xFF392658),
    ink = Color(0xFFF8F4FF),
    ink2 = Color(0xFFC9BCE8),
    ink3 = Color(0xFF8B7BB0),
    ink4 = Color(0xFF6F6191),
    action = Color(0xFFB99BFF),
    actionText = Color(0xFFB99BFF),
    actionGlow = Color(0xFFDCD0FF),
    actionDim = Color(0xFF3E2A6B),
    actionSoft = Color(0x24B99BFF),
    onAction = Color(0xFF180A2E),
    progress = Color(0xFFB4F542),
    progressText = Color(0xFFB4F542),
    progressGlow = Color(0xFFD6F5A8),
    progressDim = Color(0xFF1F2E0A),
    progressSoft = Color(0x1FB4F542),
    onProgress = Color(0xFF24350A),
    streak = Color(0xFFFF4FA3),
    streakText = Color(0xFFFF4FA3),
    streakGlow = Color(0xFFFFD1E6),
    streakDim = Color(0xFF4A0F2C),
    streakEdge = Color(0xFFB01463),
    streakSoft = Color(0x24FF4FA3),
    onStreak = Color(0xFF2A0A1B),
    destructive = Color(0xFFFF4FA3),
    destructiveText = Color(0xFFFF4FA3),
    destructiveGlow = Color(0xFFF0A8CC),
    destructiveDim = Color(0xFF7A2555),
    destructiveSoft = Color(0x1AFF4FA3),
    onDestructive = Color(0xFF2A0A1B),
    sqLight = Color(0xFFD7DDE6),
    sqDark = Color(0xFF3A4150),
    isLight = false,
  )

/**
 * Light Kinetic palette. Violet-tinted throughout: a soft lavender-white base under white panels,
 * with violet-grey ink and violet-tinted lines. Never warm, cream, or neutral grey.
 */
val KineticLightPalette =
  KineticPalette(
    bg = Color(0xFFF4F0FF),
    // No artboard defines bg2, so it is an interpolation of bg and panel3.
    bg2 = Color(0xFFEEEAF6),
    panel = Color(0xFFFFFFFF),
    panel2 = Color(0xFFF4F0FF),
    panel3 = Color(0xFFEDE4FF),
    line = Color(0xFFE4DAFB),
    lineBright = Color(0xFFC9BCE8),
    ink = Color(0xFF1A1030),
    ink2 = Color(0xFF4A3A6B),
    ink3 = Color(0xFF6F6191),
    ink4 = Color(0xFF8B7BB0),
    action = Color(0xFF6D28D9),
    actionText = Color(0xFF6D28D9),
    actionGlow = Color(0xFFB99BFF),
    actionDim = Color(0xFFEDE4FF),
    actionSoft = Color(0x1A6D28D9),
    onAction = Color(0xFFFFFFFF),
    progress = Color(0xFF6D28D9),
    progressText = Color(0xFF5B21B6),
    progressGlow = Color(0xFFB99BFF),
    progressDim = Color(0xFFEDE4FF),
    progressSoft = Color(0x1A6D28D9),
    onProgress = Color(0xFFFFFFFF),
    streak = Color(0xFFD6106B),
    streakText = Color(0xFFB01463),
    streakGlow = Color(0xFFFF4FA3),
    streakDim = Color(0xFFFFD1E6),
    streakEdge = Color(0xFFA10D50),
    streakSoft = Color(0x1AD6106B),
    onStreak = Color(0xFFFFFFFF),
    destructive = Color(0xFFD6106B),
    destructiveText = Color(0xFFB01463),
    destructiveGlow = Color(0xFFFF4FA3),
    destructiveDim = Color(0xFFFFD1E6),
    destructiveSoft = Color(0x14D6106B),
    onDestructive = Color(0xFFFFFFFF),
    sqLight = Color(0xFFE5EDF5),
    sqDark = Color(0xFF5E6A82),
    isLight = true,
  )
