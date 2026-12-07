package proj.memorchess.axl.ui.components.popup

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.comparables.shouldBeLessThan
import kotlin.test.Test
import proj.memorchess.axl.ui.setKineticContent

private const val FOOTER_TAG = "footer"
private const val PANEL_TAG = "panel"

@OptIn(ExperimentalTestApi::class)
internal class TestKineticDialog {

  @Test
  fun footerStaysVisibleWhenContentIsTallerThanTheWindow() = runComposeUiTest {
    setKineticContent {
      KineticDialog(
        visible = true,
        onDismissRequest = {},
        buttons = {
          TextButton(onClick = {}, modifier = Modifier.testTag(FOOTER_TAG)) { Text("Create") }
        },
      ) {
        Box(Modifier.height(3000.dp))
      }
    }

    onNodeWithTag(FOOTER_TAG).assertIsDisplayed()
  }

  @Test
  fun shortContentKeepsItsNaturalHeight() = runComposeUiTest {
    setKineticContent {
      KineticDialog(
        visible = true,
        onDismissRequest = {},
        modifier = Modifier.testTag(PANEL_TAG),
        buttons = { TextButton(onClick = {}) { Text("Create") } },
      ) {
        Box(Modifier.height(40.dp))
      }
    }

    val bounds = onNodeWithTag(PANEL_TAG).getUnclippedBoundsInRoot()

    (bounds.bottom - bounds.top) shouldBeLessThan 300.dp
  }
}
