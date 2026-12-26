package ee.schimke.meshcore.app.ui

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import ee.schimke.meshcore.app.ui.theme.MeshcoreTheme
import ee.schimke.meshcore.components.generated.resources.Res
import ee.schimke.meshcore.components.generated.resources.btn_cancel
import ee.schimke.meshcore.components.generated.resources.btn_connect
import ee.schimke.meshcore.components.generated.resources.btn_find_radio
import ee.schimke.meshcore.components.generated.resources.btn_forget
import ee.schimke.meshcore.components.generated.resources.btn_view
import ee.schimke.meshcore.components.generated.resources.cd_delete
import ee.schimke.meshcore.components.generated.resources.cd_favorite
import ee.schimke.meshcore.components.generated.resources.cd_unfavorite
import ee.schimke.meshcore.components.generated.resources.cd_view_cached
import ee.schimke.meshcore.components.generated.resources.forget_body
import ee.schimke.meshcore.components.generated.resources.forget_title
import ee.schimke.meshcore.components.generated.resources.saved_connected
import ee.schimke.meshcore.components.generated.resources.saved_contacts_count
import ee.schimke.meshcore.components.generated.resources.saved_empty
import ee.schimke.meshcore.components.generated.resources.saved_empty_hint
import ee.schimke.meshcore.core.model.BatteryInfo
import ee.schimke.meshcore.data.repository.SavedDevice
import ee.schimke.meshcore.data.repository.SavedDeviceWithState
import ee.schimke.meshcore.data.repository.SavedTransport
import org.jetbrains.compose.resources.stringResource

/**
 * Stateless saved-devices list: shown as the first tab on the scanner screen. Callers wire the
 * connect/forget/favorite callbacks to the
 * [ee.schimke.meshcore.app.connection.AppConnectionController] so all network operations stay off
 * the UI scope.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedDevicesPanel(
  devices: List<SavedDeviceWithState>,
  busy: Boolean,
  onConnect: (SavedDevice) -> Unit,
  onForget: (SavedDevice) -> Unit,
  onToggleFavorite: (SavedDevice) -> Unit,
  modifier: Modifier = Modifier,
  connectedDeviceId: String? = null,
  // Developer option: null hides the "View cached" action.
  onViewCached: ((SavedDevice) -> Unit)? = null,
  onFindRadio: (() -> Unit)? = null,
) {
  // Forgetting also deletes the device's message history, so it always asks first.
  var confirmForget by remember { mutableStateOf<SavedDevice?>(null) }
  confirmForget?.let { device ->
    ForgetDeviceDialog(
      label = device.label,
      onConfirm = {
        confirmForget = null
        onForget(device)
      },
      onDismiss = { confirmForget = null },
    )
  }
  if (devices.isEmpty()) {
    SavedDevicesEmpty(modifier, onFindRadio)
    return
  }
  val forgetLabel = stringResource(Res.string.btn_forget)
  LazyColumn(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    items(devices, key = { it.device.id }, contentType = { "saved-device" }) { item ->
      val device = item.device
      val itemModifier = Modifier.animateItem()
      val dismissState = rememberSwipeToDismissBoxState()
      LaunchedEffect(dismissState.currentValue) {
        if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
          confirmForget = device
          dismissState.reset()
        }
      }
      SwipeToDismissBox(
        // Swiping isn't possible with a screen reader; offer the same thing as an action.
        modifier =
          itemModifier.semantics {
            customActions =
              listOf(
                CustomAccessibilityAction(forgetLabel) {
                  confirmForget = device
                  true
                },
              )
          },
        state = dismissState,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
          Box(
            modifier =
              Modifier.fillMaxSize()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.errorContainer)
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.CenterEnd,
          ) {
            Icon(
              imageVector = Icons.Rounded.Delete,
              contentDescription = stringResource(Res.string.cd_delete),
              tint = MaterialTheme.colorScheme.onErrorContainer,
            )
          }
        },
      ) {
        SavedDeviceRow(
          device = device,
          batteryMillivolts = item.batteryMillivolts,
          contactsCount = item.contactsCount,
          busy = busy,
          isConnected = device.id == connectedDeviceId,
          onConnect = { onConnect(device) },
          onToggleFavorite = { onToggleFavorite(device) },
          onViewCached = onViewCached?.let { view -> { view(device) } },
        )
      }
    }
  }
}

@Composable
private fun SavedDeviceRow(
  device: SavedDevice,
  batteryMillivolts: Int?,
  contactsCount: Int,
  busy: Boolean,
  isConnected: Boolean,
  onConnect: () -> Unit,
  onToggleFavorite: () -> Unit,
  onViewCached: (() -> Unit)?,
) {
  val icon: ImageVector =
    when (device.transport) {
      is SavedTransport.Ble -> Icons.Rounded.Bluetooth
      is SavedTransport.Tcp -> Icons.Rounded.Lan
      is SavedTransport.Usb -> Icons.Rounded.Usb
    }
  val connectedLabel = stringResource(Res.string.saved_connected)
  val contactsLabel =
    if (contactsCount > 0) stringResource(Res.string.saved_contacts_count, contactsCount) else null
  val subtitle: String = buildString {
    if (isConnected) append(connectedLabel).append(" · ")
    val batteryStr = batteryMillivolts?.let { "${BatteryInfo(it, 0, 0).estimatePercent()}%" }
    val contactsStr = contactsLabel
    val parts = listOfNotNull(batteryStr, contactsStr)
    if (parts.isNotEmpty()) {
      append(parts.joinToString(" · "))
    } else {
      when (val t = device.transport) {
        is SavedTransport.Ble -> append(t.identifier)
        is SavedTransport.Tcp -> append("${t.host}:${t.port}")
        is SavedTransport.Usb -> append(t.className)
      }
    }
  }
  val containerColor =
    when {
      isConnected -> MaterialTheme.colorScheme.primaryContainer
      else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
  val contentColor =
    when {
      isConnected -> MaterialTheme.colorScheme.onPrimaryContainer
      else -> MaterialTheme.colorScheme.onSurface
    }
  val subtleColor =
    when {
      isConnected -> MaterialTheme.colorScheme.onPrimaryContainer
      else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
  Card(
    modifier = Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = containerColor),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = if (isConnected) contentColor else MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(24.dp),
      )
      Column(
        modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        Text(
          text = device.label,
          style = MaterialTheme.typography.titleMedium,
          color = contentColor,
        )
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
          color = subtleColor,
        )
      }
      IconButton(onClick = onToggleFavorite) {
        Icon(
          imageVector = if (device.favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
          contentDescription =
            if (device.favorite) stringResource(Res.string.cd_unfavorite)
            else stringResource(Res.string.cd_favorite),
          tint =
            if (device.favorite && !isConnected) MaterialTheme.colorScheme.primary else subtleColor,
        )
      }
      if (isConnected) {
        Button(onClick = onConnect) { Text(stringResource(Res.string.btn_view)) }
      } else {
        if (onViewCached != null && contactsCount > 0) {
          IconButton(onClick = onViewCached) {
            Icon(
              imageVector = Icons.Rounded.Info,
              contentDescription = stringResource(Res.string.cd_view_cached),
              tint = subtleColor,
              modifier = Modifier.size(20.dp),
            )
          }
        }
        FilledTonalButton(enabled = !busy, onClick = onConnect) {
          Text(stringResource(Res.string.btn_connect))
        }
      }
    }
  }
}

@Composable
private fun ForgetDeviceDialog(label: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(Res.string.forget_title, label)) },
    text = { Text(stringResource(Res.string.forget_body)) },
    confirmButton = {
      TextButton(
        onClick = onConfirm,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
      ) {
        Text(stringResource(Res.string.btn_forget))
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text(stringResource(Res.string.btn_cancel)) }
    },
  )
}

@Composable
private fun SavedDevicesEmpty(modifier: Modifier = Modifier, onFindRadio: (() -> Unit)? = null) {
  Box(
    modifier = modifier.fillMaxWidth().padding(vertical = 32.dp),
    contentAlignment = Alignment.Center,
  ) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
      Icon(
        imageVector = Icons.Rounded.StarBorder,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(36.dp),
      )
      Spacer(Modifier.height(6.dp))
      Text(
        text = stringResource(Res.string.saved_empty),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Text(
        text = stringResource(Res.string.saved_empty_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
      )
      if (onFindRadio != null) {
        Spacer(Modifier.height(16.dp))
        Button(onClick = onFindRadio) { Text(stringResource(Res.string.btn_find_radio)) }
      }
    }
  }
}

// --- Previews -------------------------------------------------------------

private fun sampleDevices(): List<SavedDeviceWithState> =
  listOf(
    SavedDeviceWithState(
      device =
        SavedDevice(
          id = "ble:C7:8D:8C:45:5F:78",
          label = "node-peak",
          transport = SavedTransport.Ble("C7:8D:8C:45:5F:78", "MeshCore-ABCD"),
          favorite = true,
          lastConnectedAtMs = 1_700_100_000_000,
        ),
      batteryMillivolts = 3980,
      contactsCount = 5,
    ),
    SavedDeviceWithState(
      device =
        SavedDevice(
          id = "ble:A1:B2:C3:D4:E5:F6",
          label = "base-station",
          transport = SavedTransport.Ble("A1:B2:C3:D4:E5:F6", "MeshCore-1234"),
          favorite = false,
          lastConnectedAtMs = 1_700_050_000_000,
        ),
      batteryMillivolts = 3210,
      contactsCount = 2,
    ),
    SavedDeviceWithState(
      device =
        SavedDevice(
          id = "tcp:192.168.1.10:5000",
          label = "192.168.1.10:5000",
          transport = SavedTransport.Tcp("192.168.1.10", 5000),
          favorite = false,
          lastConnectedAtMs = 1_700_000_000_000,
        ),
    ),
  )

@Preview(showBackground = true, name = "Light")
@Preview(
  showBackground = true,
  name = "Dark",
  uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun SavedDevicesPopulatedPreview() {
  MeshcoreTheme {
    Column(Modifier.padding(16.dp)) {
      SavedDevicesPanel(
        devices = sampleDevices(),
        busy = false,
        connectedDeviceId = "ble:C7:8D:8C:45:5F:78",
        onConnect = {},
        onForget = {},
        onToggleFavorite = {},
      )
    }
  }
}

@Preview(showBackground = true, name = "Light")
@Preview(
  showBackground = true,
  name = "Dark",
  uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun SavedDevicesEmptyPreview() {
  MeshcoreTheme {
    Column(Modifier.padding(16.dp)) {
      SavedDevicesPanel(
        devices = emptyList(),
        busy = false,
        onConnect = {},
        onForget = {},
        onToggleFavorite = {},
      )
    }
  }
}
