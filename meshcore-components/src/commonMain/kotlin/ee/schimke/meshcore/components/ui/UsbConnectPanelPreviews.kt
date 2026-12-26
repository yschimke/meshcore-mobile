package ee.schimke.meshcore.components.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.tooling.preview.Preview
import ee.schimke.meshcore.components.ui.theme.MeshcoreTheme
import ee.schimke.meshcore.core.manager.MeshCoreManager

// The browser (and Wasmo) app's connect screen. The page's own notices sit above it and aren't
// Compose, so they aren't shown here.

@Composable
private fun browserConnectPreview(
  supported: Boolean = true,
  error: String? = null,
  radios: List<UsbRadio> = emptyList(),
) {
  MeshcoreTheme {
    MeshcoreClientApp(remember { MeshCoreManager() }) { busy ->
      UsbConnectPanel(
        supported = supported,
        busy = busy,
        error = error,
        radios = radios,
        onConnect = {},
        onConnectRadio = {},
        onForget = {},
      )
    }
  }
}

@Preview(
  showBackground = true,
  widthDp = 1200,
  heightDp = 800,
  name = "Browser connect — first run",
)
@Composable
fun BrowserConnectFirstRunPreview() = browserConnectPreview()

/** The radio was unplugged: it is still in the list and reconnects when plugged back in. */
@Preview(
  showBackground = true,
  widthDp = 1200,
  heightDp = 800,
  name = "Browser connect — unplugged",
)
@Preview(
  showBackground = true,
  widthDp = 390,
  heightDp = 780,
  uiMode = 0x20,
  name = "Browser connect — unplugged, narrow dark",
)
@Composable
fun BrowserConnectUnpluggedPreview() =
  browserConnectPreview(
    error = "The radio was disconnected. Plug it back in to reconnect.",
    radios = listOf(UsbRadio("a1b2c3d4", "Base station"), UsbRadio("9f8e7d6c", "Handheld")),
  )

@Preview(
  showBackground = true,
  widthDp = 390,
  heightDp = 780,
  name = "Browser connect — unsupported",
)
@Composable
fun BrowserConnectUnsupportedPreview() = browserConnectPreview(supported = false)
