package proj.memorchess.axl.ui.components.settings.sections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.axl_lvy.stockfish_multiplatform.StockfishInstall
import fr.axl_lvy.stockfish_multiplatform.installedStockfish
import kotlin.math.roundToInt
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.settings_best_move_arrow
import memorchess.composeapp.generated.resources.settings_engine_depth
import memorchess.composeapp.generated.resources.settings_engine_depth_infinite
import memorchess.composeapp.generated.resources.settings_engine_depth_min
import memorchess.composeapp.generated.resources.settings_eval_bar
import org.jetbrains.compose.resources.stringResource
import proj.memorchess.axl.core.config.BEST_MOVE_ARROW_ENABLED_SETTING
import proj.memorchess.axl.core.config.ENGINE_MAX_DEPTH_SETTING
import proj.memorchess.axl.core.config.EVAL_BAR_ENABLED_SETTING
import proj.memorchess.axl.ui.components.controls.KineticSlider
import proj.memorchess.axl.ui.components.controls.KineticSliderLabels
import proj.memorchess.axl.ui.components.controls.KineticToggleRow

/**
 * Engine & Analysis settings section content. Renders the engine install panel, two toggle rows
 * (evaluation bar, best-move arrow), disabled while no engine is installed, and a slider for engine
 * max depth.
 *
 * The maximum depth is stored as `0` (infinite) and shown as the infinity sign.
 *
 * @param reloadKey value used to force re-reading the persisted settings on external reloads.
 */
@Composable
fun EngineAndAnalysisSection(reloadKey: Any) {
  var evalEnabled by remember(reloadKey) { mutableStateOf(EVAL_BAR_ENABLED_SETTING.getValue()) }
  var arrowEnabled by
    remember(reloadKey) { mutableStateOf(BEST_MOVE_ARROW_ENABLED_SETTING.getValue()) }
  var depth by
    remember(reloadKey) {
      mutableStateOf(
        run {
          val stored = ENGINE_MAX_DEPTH_SETTING.getValue()
          if (stored == 0) 26f else stored.toFloat()
        },
      )
    }
  val install by installedStockfish.collectAsState()
  val engineInstalled = install != StockfishInstall.None
  val depthLabel = stringResource(Res.string.settings_engine_depth)
  val depthMin = stringResource(Res.string.settings_engine_depth_min)
  val infinite = stringResource(Res.string.settings_engine_depth_infinite)

  Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
    EngineInstallSection()
    KineticToggleRow(
      label = stringResource(Res.string.settings_eval_bar),
      checked = evalEnabled,
      onCheckedChange = {
        evalEnabled = it
        EVAL_BAR_ENABLED_SETTING.setValue(it)
      },
      testTag = EVAL_BAR_ENABLED_SETTING.name,
      enabled = engineInstalled,
    )
    KineticToggleRow(
      label = stringResource(Res.string.settings_best_move_arrow),
      checked = arrowEnabled,
      onCheckedChange = {
        arrowEnabled = it
        BEST_MOVE_ARROW_ENABLED_SETTING.setValue(it)
      },
      testTag = BEST_MOVE_ARROW_ENABLED_SETTING.name,
      enabled = engineInstalled,
    )
    KineticSlider(
      value = depth,
      onValueChange = {
        depth = it
        val intVal = it.roundToInt()
        ENGINE_MAX_DEPTH_SETTING.setValue(if (intVal >= 26) 0 else intVal)
      },
      modifier = Modifier.fillMaxWidth(),
      range = 5f..26f,
      labels =
        KineticSliderLabels(
          label = depthLabel,
          valueFormatter = {
            val intVal = it.roundToInt()
            if (intVal >= 26) infinite else intVal.toString()
          },
          minLabel = depthMin,
          maxLabel = infinite,
        ),
      sliderTestTag = ENGINE_MAX_DEPTH_SETTING.name,
    )
  }
}
