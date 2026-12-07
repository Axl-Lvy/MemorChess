package proj.memorchess.axl.core.config

import com.russhwolf.settings.Settings
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import proj.memorchess.axl.ui.theme.AppThemeSetting
import proj.memorchess.axl.ui.theme.ChessBoardColorScheme

/** Delay after each move in training mode before the next move loads. */
val TRAINING_MOVE_DELAY_SETTING = DurationBasedConfigItem("trainingMoveDelay", 1.seconds)

/** Speed of the piece slide animation played on the board after each move. */
val MOVE_ANIMATION_SPEED_SETTING =
  EnumBasedAppConfigItem.from("moveAnimationSpeed", MoveAnimationSpeed.NORMAL)

val APP_THEME_SETTING = EnumBasedAppConfigItem.from("appTheme", AppThemeSetting.SYSTEM)

val CHESS_BOARD_COLOR_SETTING =
  EnumBasedAppConfigItem.from("chessBoardColor", ChessBoardColorScheme.KINETIC_VIOLET)

/** Whether the evaluation bar is shown next to the board. */
val EVAL_BAR_ENABLED_SETTING = BooleanBasedConfigItem("evalBarEnabled", false)

/** Whether the best-move arrow overlay is drawn on the board. */
val BEST_MOVE_ARROW_ENABLED_SETTING = BooleanBasedConfigItem("bestMoveArrowEnabled", false)

/**
 * Whether motion is reduced: springs become flat tweens and the streak milestone celebration is
 * skipped.
 */
val REDUCE_MOTION_SETTING = BooleanBasedConfigItem("reduceMotionEnabled", false)

/** Whether the Training page celebrates streak milestones. On by default. */
val CELEBRATE_STREAK_MILESTONES_SETTING = BooleanBasedConfigItem("celebrateStreakMilestones", true)

/**
 * Maximum search depth for the Stockfish engine.
 *
 * Values 5–25 are literal depths; 0 means infinite (pass `null` to the engine).
 */
val ENGINE_MAX_DEPTH_SETTING = IntBasedConfigItem("engineMaxDepth", 20)

/** Whether the scheduler spreads review intervals randomly. Off by default. */
val FUZZ_ENABLED_SETTING = BooleanBasedConfigItem("schedulingFuzzEnabled", false)

/** Whether the scheduler runs sub-day learning steps. On by default. */
val SHORT_TERM_ENABLED_SETTING = BooleanBasedConfigItem("schedulingShortTermEnabled", true)

/** Maximum number of new positions introduced per day. Zero introduces none. */
val MAX_NEW_MOVES_PER_DAY_SETTING = IntBasedConfigItem("maxNewMovesPerDay", 10)

/**
 * Maximum number of positions trained per day, reviews and new positions combined. Zero serves
 * nothing, except cards mid learning steps.
 */
val MAX_TOTAL_MOVES_PER_DAY_SETTING = IntBasedConfigItem("maxTotalMovesPerDay", 100)

/** Raw JSON of the cached repertoire catalog manifest. Empty when none is cached. */
val REPERTOIRE_MANIFEST_CACHE_SETTING = StringBasedConfig("repertoireManifestCache", "")

/** Moment the cached repertoire catalog manifest was fetched, used for staleness checks. */
val REPERTOIRE_MANIFEST_FETCHED_AT_SETTING =
  TimeBasedConfig("repertoireManifestFetchedAt", Instant.DISTANT_PAST)

/** Comma joined `localId=slug` pairs recording each repertoire's last published public slug. */
val PUBLISHED_REPERTOIRES_SETTING = StringBasedConfig("publishedRepertoireSlugs", "")

val ALL_SETTINGS_ITEMS =
  listOf(
    TRAINING_MOVE_DELAY_SETTING,
    MOVE_ANIMATION_SPEED_SETTING,
    APP_THEME_SETTING,
    CHESS_BOARD_COLOR_SETTING,
    EVAL_BAR_ENABLED_SETTING,
    BEST_MOVE_ARROW_ENABLED_SETTING,
    REDUCE_MOTION_SETTING,
    CELEBRATE_STREAK_MILESTONES_SETTING,
    ENGINE_MAX_DEPTH_SETTING,
    FUZZ_ENABLED_SETTING,
    SHORT_TERM_ENABLED_SETTING,
    MAX_NEW_MOVES_PER_DAY_SETTING,
    MAX_TOTAL_MOVES_PER_DAY_SETTING,
    REPERTOIRE_MANIFEST_CACHE_SETTING,
    REPERTOIRE_MANIFEST_FETCHED_AT_SETTING,
    PUBLISHED_REPERTOIRES_SETTING,
  )

internal expect fun getPlatformSpecificSettings(): Settings
