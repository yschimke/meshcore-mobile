package ee.schimke.meshcore.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ee.schimke.meshcore.app.connection.ConnectionUiState
import ee.schimke.meshcore.app.di.LocalAppGraph
import ee.schimke.meshcore.app.ui.theme.Dimens
import ee.schimke.meshcore.app.ui.theme.MeshcoreTheme
import ee.schimke.meshcore.components.generated.resources.Res
import ee.schimke.meshcore.components.generated.resources.cd_settings
import ee.schimke.meshcore.components.generated.resources.tab_bluetooth
import ee.schimke.meshcore.components.generated.resources.tab_saved
import ee.schimke.meshcore.components.ui.BleDeviceList
import ee.schimke.meshcore.components.ui.BleDeviceRow
import ee.schimke.meshcore.components.ui.BlePermissionPanel
import ee.schimke.meshcore.components.ui.BluetoothOffPanel
import ee.schimke.meshcore.components.ui.ScanStatusBar
import ee.schimke.meshcore.components.ui.TcpConnectPanel
import ee.schimke.meshcore.components.ui.UsbPortCard
import ee.schimke.meshcore.components.ui.UsbPortsPanel
import ee.schimke.meshcore.mobile.ui.BleScannerPanel
import ee.schimke.meshcore.session.ConnectionRequest
import org.jetbrains.compose.resources.stringResource

private const val SAVED_TAB = 0
private const val BLUETOOTH_TAB = 1

// Stateful entry point. All network side effects live in
// [AppConnectionController]; this composable only forwards user
// intent and renders what the controller publishes. That means:
//   - no rememberCoroutineScope for network ops
//   - no direct MeshCoreManager / ManagerState references
//
// [onConnect] is invoked as soon as the controller leaves Idle, so navigation to DeviceScreen is
// driven
// by connection intent, not by screen click-handlers.
@Composable
fun ScannerScreen(
  onConnect: () -> Unit,
  developerMode: Boolean = false,
  onViewCachedDevice: (String) -> Unit = {},
  onOpenSettings: () -> Unit = {},
) {
  val app = LocalAppGraph.current
  val controller = app.connectionController
  val uiState by controller.state.collectAsStateWithLifecycle()
  // observeDevicesWithState() builds a new combined Room Flow per call; remember it so a
  // recomposition (connection state change, etc.) doesn't restart the collector and its queries.
  val savedDevices by
    remember(app.repository) { app.repository.observeDevicesWithState() }
      .collectAsStateWithLifecycle(initialValue = null)
  val connectedDeviceId by controller.connectedDeviceId.collectAsStateWithLifecycle()
  val busy = uiState is ConnectionUiState.Connecting

  LaunchedEffect(uiState) {
    // Everything but Idle belongs on the device screen: a request can also fail straight away
    // (a USB radio, say), and only that screen shows why.
    if (uiState !is ConnectionUiState.Idle) onConnect()
  }

  val devices = savedDevices
  ScannerBody(
    onOpenSettings = onOpenSettings,
    developerMode = developerMode,
    // With nothing saved yet, the only useful thing to do is look for a radio.
    initialTab = devices?.let { if (it.isEmpty()) BLUETOOTH_TAB else SAVED_TAB },
    savedContent = { showBluetooth ->
      SavedDevicesPanel(
        devices = devices ?: return@ScannerBody,
        onFindRadio = showBluetooth,
        busy = busy,
        connectedDeviceId = connectedDeviceId,
        onConnect = { device ->
          if (device.id == connectedDeviceId) {
            onConnect() // navigate to device screen
          } else if (!busy) {
            controller.requestReconnect(device)
          }
        },
        onForget = { device -> controller.forgetSavedDevice(device.id) },
        onToggleFavorite = { device -> controller.toggleFavorite(device.id) },
        onViewCached = if (developerMode) ({ device -> onViewCachedDevice(device.id) }) else null,
      )
    },
    bleContent = {
      BleScannerPanel(
        busy = busy,
        developerMode = developerMode,
        onConnect = { row ->
          if (!busy) controller.requestConnect(ConnectionRequest.Ble(row.identifier, row.name))
        },
      )
    },
    usbContent = {
      UsbPortsPanel(
        busy = busy,
        listPorts = { app.usbPorts.descriptors() },
        onConnect = { desc ->
          if (!busy) {
            controller.requestConnect(
              ConnectionRequest.Usb(desc.className, desc.vendorId, desc.productId),
            )
          }
        },
      )
    },
    tcpContent = {
      TcpConnectPanel(
        busy = busy,
        onConnect = { host, p ->
          if (!busy) controller.requestConnect(ConnectionRequest.Tcp(host, p))
        },
      )
    },
  )
}

/**
 * Stateless scanner screen body. Owns only the selected tab (trivial UI state) and delegates all
 * transport-specific content to slot lambdas. The USB and TCP tabs are developer options: without
 * [developerMode] only Saved and Bluetooth are offered. [savedContent] is handed a callback that
 * switches to the Bluetooth tab.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ScannerBody(
  savedContent: @Composable (showBluetooth: () -> Unit) -> Unit,
  bleContent: @Composable () -> Unit,
  usbContent: @Composable () -> Unit,
  tcpContent: @Composable () -> Unit,
  modifier: Modifier = Modifier,
  onOpenSettings: () -> Unit = {},
  developerMode: Boolean = false,
  // Null while it isn't known yet: the tabs show, with none of them open.
  initialTab: Int? = SAVED_TAB,
) {
  var selectedTab by rememberSaveable { mutableStateOf(initialTab) }
  // Only the first answer counts, and not over a tab the user has already picked.
  LaunchedEffect(initialTab) { if (selectedTab == null) selectedTab = initialTab }
  // USB / TCP are tabs 2 and 3; fall back to Saved if developer options are turned off.
  val tab = selectedTab?.let { if (!developerMode && it > 1) SAVED_TAB else it }
  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Text(
            text = "MeshCore",
            style = MaterialTheme.typography.headlineSmall,
          )
        },
        actions = {
          IconButton(onClick = onOpenSettings) {
            Icon(
              imageVector = Icons.Rounded.Settings,
              contentDescription = stringResource(Res.string.cd_settings),
            )
          }
        },
        colors =
          TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            actionIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
          ),
      )
    },
    containerColor = MaterialTheme.colorScheme.surface,
    modifier = modifier.fillMaxSize(),
  ) { padding ->
    Column(modifier = Modifier.padding(padding).fillMaxSize()) {
      PrimaryTabRow(
        selectedTabIndex = tab ?: SAVED_TAB,
        containerColor = MaterialTheme.colorScheme.surface,
      ) {
        TransportTab(
          selected = tab == 0,
          icon = Icons.Rounded.Star,
          label = stringResource(Res.string.tab_saved),
        ) {
          selectedTab = 0
        }
        TransportTab(
          selected = tab == 1,
          icon = Icons.Rounded.Bluetooth,
          label = stringResource(Res.string.tab_bluetooth),
        ) {
          selectedTab = 1
        }
        if (developerMode) {
          TransportTab(selected = tab == 2, icon = Icons.Rounded.Usb, label = "USB") {
            selectedTab = 2
          }
          TransportTab(selected = tab == 3, icon = Icons.Rounded.Lan, label = "TCP") {
            selectedTab = 3
          }
        }
      }
      val motionScheme = MaterialTheme.motionScheme
      AnimatedContent(
        targetState = tab,
        transitionSpec = {
          fadeIn(motionScheme.fastEffectsSpec()) togetherWith
            fadeOut(motionScheme.fastEffectsSpec())
        },
        label = "scannerTab",
        modifier = Modifier.fillMaxSize(),
      ) { activeTab ->
        Column(
          modifier = Modifier.fillMaxSize().padding(Dimens.ScreenPadding),
          verticalArrangement = Arrangement.spacedBy(Dimens.CardGap),
        ) {
          when (activeTab) {
            0 -> savedContent { selectedTab = BLUETOOTH_TAB }
            1 -> bleContent()
            2 -> usbContent()
            3 -> tcpContent()
          }
        }
      }
    }
  }
}

@Composable
private fun TransportTab(
  selected: Boolean,
  icon: ImageVector,
  label: String,
  onClick: () -> Unit,
) {
  Tab(
    selected = selected,
    onClick = onClick,
    text = { Text(label, style = MaterialTheme.typography.labelLarge) },
    icon = { Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp)) },
  )
}

// --- Preview fixtures -----------------------------------------------------

@Composable
private fun PreviewBleEmpty() {
  ScanStatusBar(shown = 0, meshOnly = true, onMeshOnlyChange = {})
  BleDeviceList(rows = emptyList(), busy = false, onPick = {}, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun PreviewBleFew() {
  ScanStatusBar(shown = 2, meshOnly = true, onMeshOnlyChange = {})
  BleDeviceList(
    rows =
      listOf(
        BleDeviceRow("C7:8D:8C:45:5F:78", "MeshCore-ABCD", -52),
        BleDeviceRow("A1:B2:C3:D4:E5:F6", "MeshCore-1234", -74),
      ),
    busy = false,
    onPick = {},
    modifier = Modifier.fillMaxWidth(),
  )
}

@Composable
private fun PreviewBleMany() {
  ScanStatusBar(shown = 10, meshOnly = true, onMeshOnlyChange = {})
  BleDeviceList(
    rows =
      (0 until 10).map { i ->
        BleDeviceRow(
          identifier = "AA:BB:CC:DD:EE:%02X".format(i),
          name = if (i == 3) null else "MeshCore-%04X".format(0xA000 + i),
          rssi = -40 - i * 5,
        )
      },
    busy = false,
    onPick = {},
    modifier = Modifier.fillMaxWidth().height(560.dp),
  )
}

@Composable
private fun PreviewBlePermission() {
  BlePermissionPanel(lastResult = null, onRequest = {})
}

@Composable
private fun PreviewUsbEmpty() {
  UsbPortsPanel(busy = false, listPorts = { emptyList() }, onConnect = {})
}

@Composable
private fun PreviewUsbFew() {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row {
      Text(
        text = "USB serial",
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
      )
    }
    UsbPortCard(label = "CdcAcmSerialPortWrapper", busy = false, onConnect = {})
    UsbPortCard(label = "FtdiSerialPortWrapper", busy = false, onConnect = {})
  }
}

@Composable
private fun PreviewTcpIdle() {
  TcpConnectPanel(busy = false, onConnect = { _, _ -> })
}

@Composable
private fun PreviewEmpty() {
  Text("(preview slot)")
}

@Composable
private fun PreviewSavedEmpty() {
  SavedDevicesPanel(
    devices = emptyList(),
    onFindRadio = {},
    busy = false,
    onConnect = {},
    onForget = {},
    onToggleFavorite = {},
  )
}

@Composable
private fun PreviewSavedPopulated() {
  SavedDevicesPanel(
    devices =
      listOf(
        ee.schimke.meshcore.data.repository.SavedDeviceWithState(
          device =
            ee.schimke.meshcore.data.repository.SavedDevice(
              id = "ble:C7:8D:8C:45:5F:78",
              label = "MeshCore-ABCD",
              transport =
                ee.schimke.meshcore.data.repository.SavedTransport.Ble(
                  "C7:8D:8C:45:5F:78",
                  "MeshCore-ABCD",
                ),
              favorite = true,
              lastConnectedAtMs = 1_700_100_000_000,
            ),
          batteryMillivolts = 3980,
          contactsCount = 5,
        ),
        ee.schimke.meshcore.data.repository.SavedDeviceWithState(
          device =
            ee.schimke.meshcore.data.repository.SavedDevice(
              id = "tcp:192.168.1.10:5000",
              label = "192.168.1.10:5000",
              transport =
                ee.schimke.meshcore.data.repository.SavedTransport.Tcp("192.168.1.10", 5000),
              favorite = false,
              lastConnectedAtMs = 1_700_050_000_000,
            ),
        ),
      ),
    busy = false,
    onConnect = {},
    onForget = {},
    onToggleFavorite = {},
  )
}

// --- Saved tab previews ---------------------------------------------------

@Preview(showBackground = true, showSystemUi = true, device = Devices.PIXEL_7, name = "Light")
@Preview(
  showBackground = true,
  showSystemUi = true,
  device = Devices.PIXEL_7,
  name = "Dark",
  uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun ScannerSavedEmptyPreview() {
  MeshcoreTheme {
    ScannerBody(
      savedContent = { PreviewSavedEmpty() },
      bleContent = { PreviewEmpty() },
      usbContent = { PreviewEmpty() },
      tcpContent = { PreviewEmpty() },
      initialTab = 0,
    )
  }
}

@Preview(showBackground = true, showSystemUi = true, device = Devices.PIXEL_7, name = "Light")
@Preview(
  showBackground = true,
  showSystemUi = true,
  device = Devices.PIXEL_7,
  name = "Dark",
  uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun ScannerSavedPopulatedPreview() {
  MeshcoreTheme {
    ScannerBody(
      savedContent = { PreviewSavedPopulated() },
      bleContent = { PreviewEmpty() },
      usbContent = { PreviewEmpty() },
      tcpContent = { PreviewEmpty() },
      initialTab = 0,
    )
  }
}

// --- BLE tab previews -----------------------------------------------------

@Preview(showBackground = true, showSystemUi = true, device = Devices.PIXEL_7, name = "Light")
@Preview(
  showBackground = true,
  showSystemUi = true,
  device = Devices.PIXEL_7,
  name = "Dark",
  uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun ScannerBlePermissionPreview() {
  MeshcoreTheme {
    ScannerBody(
      savedContent = { PreviewEmpty() },
      bleContent = { PreviewBlePermission() },
      usbContent = { PreviewEmpty() },
      tcpContent = { PreviewEmpty() },
      initialTab = 1,
    )
  }
}

@Preview(showBackground = true, showSystemUi = true, device = Devices.PIXEL_7, name = "Light")
@Preview(
  showBackground = true,
  showSystemUi = true,
  device = Devices.PIXEL_7,
  name = "Dark",
  uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun ScannerBluetoothOffPreview() {
  MeshcoreTheme {
    ScannerBody(
      savedContent = { PreviewEmpty() },
      bleContent = { BluetoothOffPanel(onTurnOn = {}) },
      usbContent = { PreviewEmpty() },
      tcpContent = { PreviewEmpty() },
      initialTab = 1,
    )
  }
}

@Preview(showBackground = true, showSystemUi = true, device = Devices.PIXEL_7, name = "Light")
@Preview(
  showBackground = true,
  showSystemUi = true,
  device = Devices.PIXEL_7,
  name = "Dark",
  uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun ScannerBleEmptyPreview() {
  MeshcoreTheme {
    ScannerBody(
      savedContent = { PreviewEmpty() },
      bleContent = { PreviewBleEmpty() },
      usbContent = { PreviewEmpty() },
      tcpContent = { PreviewEmpty() },
      initialTab = 1,
    )
  }
}

@Preview(showBackground = true, showSystemUi = true, device = Devices.PIXEL_7, name = "Light")
@Preview(
  showBackground = true,
  showSystemUi = true,
  device = Devices.PIXEL_7,
  name = "Dark",
  uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun ScannerBleFewPreview() {
  MeshcoreTheme {
    ScannerBody(
      savedContent = { PreviewEmpty() },
      bleContent = { PreviewBleFew() },
      usbContent = { PreviewEmpty() },
      tcpContent = { PreviewEmpty() },
      initialTab = 1,
    )
  }
}

@Preview(showBackground = true, showSystemUi = true, device = Devices.PIXEL_7, name = "Light")
@Preview(
  showBackground = true,
  showSystemUi = true,
  device = Devices.PIXEL_7,
  name = "Dark",
  uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun ScannerBleManyPreview() {
  MeshcoreTheme {
    ScannerBody(
      savedContent = { PreviewEmpty() },
      bleContent = { PreviewBleMany() },
      usbContent = { PreviewEmpty() },
      tcpContent = { PreviewEmpty() },
      initialTab = 1,
    )
  }
}

// --- USB tab previews -----------------------------------------------------

@Preview(showBackground = true, showSystemUi = true, device = Devices.PIXEL_7, name = "Light")
@Preview(
  showBackground = true,
  showSystemUi = true,
  device = Devices.PIXEL_7,
  name = "Dark",
  uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun ScannerUsbEmptyPreview() {
  MeshcoreTheme {
    ScannerBody(
      savedContent = { PreviewEmpty() },
      bleContent = { PreviewEmpty() },
      usbContent = { PreviewUsbEmpty() },
      tcpContent = { PreviewEmpty() },
      developerMode = true,
      initialTab = 2,
    )
  }
}

@Preview(showBackground = true, showSystemUi = true, device = Devices.PIXEL_7, name = "Light")
@Preview(
  showBackground = true,
  showSystemUi = true,
  device = Devices.PIXEL_7,
  name = "Dark",
  uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun ScannerUsbFewPreview() {
  MeshcoreTheme {
    ScannerBody(
      savedContent = { PreviewEmpty() },
      bleContent = { PreviewEmpty() },
      usbContent = { PreviewUsbFew() },
      tcpContent = { PreviewEmpty() },
      developerMode = true,
      initialTab = 2,
    )
  }
}

// --- TCP tab previews -----------------------------------------------------

@Preview(showBackground = true, showSystemUi = true, device = Devices.PIXEL_7, name = "Light")
@Preview(
  showBackground = true,
  showSystemUi = true,
  device = Devices.PIXEL_7,
  name = "Dark",
  uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun ScannerTcpPreview() {
  MeshcoreTheme {
    ScannerBody(
      savedContent = { PreviewEmpty() },
      bleContent = { PreviewEmpty() },
      usbContent = { PreviewEmpty() },
      tcpContent = { PreviewTcpIdle() },
      developerMode = true,
      initialTab = 3,
    )
  }
}
