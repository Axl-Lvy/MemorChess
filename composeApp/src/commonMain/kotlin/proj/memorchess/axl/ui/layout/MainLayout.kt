package proj.memorchess.axl.ui.layout

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Scaffold
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.window.core.layout.WindowSizeClass

/**
 * Main layout for the application. Picks the chrome from the window size:
 * - **Wide and tall**: a left [desktopRail], with no top or bottom bar.
 * - **Compact height** (phone landscape, or a short window): a left [sideBar], with no top or
 *   bottom bar. Takes priority over wide and tall, since a landscape phone can be wide.
 * - **Otherwise**: a [topBar] above and a [bottomBar] below the content.
 *
 * @param windowSizeClass Window size class driving wide/narrow + height behaviour.
 * @param topBar Top bar slot; rendered on narrow-portrait screens only.
 * @param bottomBar Bottom bar slot; rendered on narrow-portrait screens only.
 * @param sideBar Left side bar slot; rendered on compact-height screens only.
 * @param desktopRail Left rail slot; rendered on wide+tall (true desktop) screens only.
 * @param content Main content slot, receives the scaffold inner padding.
 */
@Composable
fun MainLayout(
  windowSizeClass: WindowSizeClass = currentWindowAdaptiveInfo().windowSizeClass,
  topBar: @Composable () -> Unit = {},
  bottomBar: @Composable () -> Unit = {},
  sideBar: @Composable () -> Unit = {},
  desktopRail: @Composable () -> Unit = {},
  content: @Composable (PaddingValues) -> Unit,
) {
  val isWide by
    remember(windowSizeClass) {
      derivedStateOf {
        windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND)
      }
    }
  val isCompactHeight by
    remember(windowSizeClass) {
      derivedStateOf {
        !windowSizeClass.isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND)
      }
    }
  // Height alone picks the side bar: a landscape phone can be wide but still short.
  val useSideBar = isCompactHeight
  val useDesktopRail = isWide && !isCompactHeight

  when {
    useSideBar -> {
      Row(modifier = Modifier.fillMaxSize()) {
        sideBar()
        Scaffold(
          modifier = Modifier.fillMaxSize(),
          // Side bar consumes the system-bar insets; pass empty insets to the scaffold.
          contentWindowInsets = WindowInsets(0),
        ) { innerPadding ->
          content(innerPadding)
        }
      }
    }
    useDesktopRail -> {
      Row(modifier = Modifier.fillMaxSize()) {
        desktopRail()
        Scaffold(
          modifier = Modifier.fillMaxSize(),
          contentWindowInsets = WindowInsets(0),
        ) { innerPadding ->
          content(innerPadding)
        }
      }
    }
    else -> {
      // Narrow portrait, the only branch left.
      Scaffold(
        topBar = topBar,
        bottomBar = bottomBar,
        // The top and bottom bars consume the system bar insets themselves so we pass empty insets
        // to the scaffold — otherwise the content area would be padded twice.
        contentWindowInsets = WindowInsets(0),
      ) { innerPadding ->
        content(innerPadding)
      }
    }
  }
}
