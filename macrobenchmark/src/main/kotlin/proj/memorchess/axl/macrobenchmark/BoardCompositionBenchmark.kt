package proj.memorchess.axl.macrobenchmark

import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.TraceSectionMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Measures composing the chess board when navigating to Explore. Each iteration starts on Settings,
 * so the board is composed from scratch inside the measured window.
 *
 * Carries no frame timing metric, since composition tracing skews frame numbers.
 * [ScreenNavigationBenchmark] is the frame timing source.
 */
@OptIn(ExperimentalMetricApi::class)
@RunWith(AndroidJUnit4::class)
class BoardCompositionBenchmark {

  @get:Rule val benchmarkRule = MacrobenchmarkRule()

  @Test
  fun boardCompositionOnExploreEntry() {
    benchmarkRule.measureRepeated(
      packageName = TARGET_PACKAGE,
      metrics = listOf(TraceSectionMetric("%BoardGrid%", TraceSectionMetric.Mode.Sum)),
      iterations = 10,
      startupMode = StartupMode.WARM,
      setupBlock = {
        startActivityAndWait()
        navigateTo("Settings")
      },
    ) {
      navigateTo("Explore")
    }
  }
}
