package proj.memorchess.axl

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.app_logo
import org.jetbrains.compose.resources.painterResource
import proj.memorchess.axl.ui.KoinStarterApp

fun main() = launchDesktopWindow("Memor Chess")

/** Opens the desktop window titled [title] and blocks until it is closed. */
internal fun launchDesktopWindow(title: String) = application {
  Window(
    onCloseRequest = ::exitApplication,
    alwaysOnTop = true,
    title = title,
    icon = painterResource(Res.drawable.app_logo),
  ) {
    KoinStarterApp()
  }
}
