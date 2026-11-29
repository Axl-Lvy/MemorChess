package proj.memorchess.axl.core.config

import kotlin.time.Duration.Companion.seconds

/** Minimum time to show the loading screen. */
val MINIMUM_LOADING_TIME_SETTING = DurationBasedConfigItem("minimumLoadingTime", 0.5.seconds)
