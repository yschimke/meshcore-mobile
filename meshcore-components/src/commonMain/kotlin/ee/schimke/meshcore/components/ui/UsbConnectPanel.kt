package ee.schimke.meshcore.components.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** A radio in [UsbConnectPanel]'s list. [key] is its public key. */
data class UsbRadio(val key: String, val name: String)

/**
 * The browser's connection panel: a USB radio picked through Web Serial, or one connected before.
 * [supported] is false in browsers without Web Serial, which can't connect at all.
 */
@Composable
fun UsbConnectPanel(
  supported: Boolean,
  busy: Boolean,
  error: String?,
  radios: List<UsbRadio>,
  onConnect: () -> Unit,
  onConnectRadio: (UsbRadio) -> Unit,
  onForget: (UsbRadio) -> Unit,
  modifier: Modifier = Modifier,
) {
  var forgetting by remember { mutableStateOf<UsbRadio?>(null) }
  Column(modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
    if (supported) {
      Text("Plug in a MeshCore companion radio by USB, then choose its serial port.")
    } else {
      Text(
        "This browser can't connect to a USB radio. Open this page in Chrome or Edge on a computer. " +
          "On an Android phone, the MeshCore app connects by Bluetooth.",
      )
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Button(enabled = supported && !busy, onClick = onConnect) {
      Text(if (busy) "Connecting…" else "Connect USB radio")
    }
    if (radios.isNotEmpty()) {
      Text("Your radios", style = MaterialTheme.typography.titleMedium)
      radios.forEach { radio ->
        RadioRow(
          radio = radio,
          enabled = supported && !busy,
          onConnect = { onConnectRadio(radio) },
          onForget = { forgetting = radio },
        )
      }
    }
  }
  forgetting?.let { radio ->
    AlertDialog(
      onDismissRequest = { forgetting = null },
      title = { Text("Forget ${radio.displayName}?") },
      text = { Text("This also deletes its messages saved in this browser.") },
      confirmButton = {
        TextButton(
          onClick = {
            forgetting = null
            onForget(radio)
          },
        ) {
          Text("Forget radio")
        }
      },
      dismissButton = { TextButton(onClick = { forgetting = null }) { Text("Cancel") } },
    )
  }
}

private val UsbRadio.displayName
  get() = name.ifBlank { "Unnamed radio" }

@Composable
private fun RadioRow(
  radio: UsbRadio,
  enabled: Boolean,
  onConnect: () -> Unit,
  onForget: () -> Unit,
) {
  OutlinedCard(Modifier.fillMaxWidth()) {
    Row(
      Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Column(Modifier.weight(1f)) {
        Text(radio.displayName, style = MaterialTheme.typography.bodyLarge)
        Text(
          radio.key.take(8),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      TextButton(onClick = onForget) { Text("Forget") }
      Button(enabled = enabled, onClick = onConnect) { Text("Connect") }
    }
  }
}
