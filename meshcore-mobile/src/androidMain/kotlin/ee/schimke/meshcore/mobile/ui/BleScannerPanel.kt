package ee.schimke.meshcore.mobile.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import ee.schimke.meshcore.components.ui.BleDeviceRow
import ee.schimke.meshcore.components.ui.BlePermissionPanel
import ee.schimke.meshcore.components.ui.BleScannerContent
import ee.schimke.meshcore.components.ui.BluetoothOffPanel
import ee.schimke.meshcore.components.ui.isMeshCoreName
import ee.schimke.meshcore.transport.ble.BleAdvertisement
import ee.schimke.meshcore.transport.ble.BleScanner

/**
 * Stateful BLE connect panel: owns the runtime permission flow and the Kable [BleScanner], and
 * renders the live device list via the transport-free [BleScannerContent] from
 * `meshcore-components`.
 *
 * This lives in the Android integration layer (not in the reusable UI module) so that the BLE
 * transport dependency stays out of `meshcore-components`. Callers receive a transport-agnostic
 * [BleDeviceRow] to connect to.
 *
 * Only MeshCore radios are listed unless [developerMode] is on, which adds the "MeshCore only"
 * switch to show every BLE device.
 */
@Composable
fun BleScannerPanel(
  busy: Boolean,
  onConnect: (BleDeviceRow) -> Unit,
  modifier: Modifier = Modifier,
  developerMode: Boolean = false,
) {
  val context = LocalContext.current
  // BLE perms gate the scanner UI. POST_NOTIFICATIONS (Android 13+) is
  // requested alongside but not gating — a denied notification permission
  // shouldn't block connecting, it just means the foreground-service
  // notification won't appear.
  val blePerms = remember {
    arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
  }
  val requestedPerms = remember {
    buildList {
      addAll(blePerms)
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        add(Manifest.permission.POST_NOTIFICATIONS)
      }
    }
      .toTypedArray()
  }
  fun checkGranted(): Boolean = blePerms.all {
    ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
  }
  var granted by remember { mutableStateOf(checkGranted()) }
  var lastResult by remember { mutableStateOf<Map<String, Boolean>?>(null) }
  var permanentlyDenied by remember { mutableStateOf(false) }
  val activity = LocalActivity.current
  val launcher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result
      ->
      lastResult = result
      granted = blePerms.all { result[it] == true }
      // No rationale after a refusal means Android won't show the dialog again.
      permanentlyDenied = !granted && blePerms.none { activity?.shouldShowRequestPermissionRationale(it) == true }
    }
  LaunchedEffect(Unit) {
    granted = checkGranted()
    // Existing users already granted BLE but never saw a POST_NOTIFICATIONS
    // prompt (that permission was added later). Ask for anything still
    // missing on first entry; system dialog is a no-op for granted perms
    // and won't re-show after the user has denied twice.
    if (
      granted &&
        requestedPerms.any {
          ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
    ) {
      launcher.launch(requestedPerms)
    }
  }

  if (!granted) {
    // The permission can be granted in system settings, outside our request.
    LifecycleResumeEffect(Unit) {
      granted = checkGranted()
      onPauseOrDispose {}
    }
    BlePermissionPanel(
      lastResult,
      onRequest = { launcher.launch(requestedPerms) },
      modifier,
      onOpenSettings =
        if (permanentlyDenied) {
          {
            context.startActivity(
              Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
              )
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
          }
        } else null,
    )
    return
  }

  // Scanning only starts once Bluetooth is on, and restarts when it is turned back on.
  if (!rememberBluetoothEnabled()) {
    val enableLauncher =
      rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    BluetoothOffPanel(
      onTurnOn = { enableLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) },
      modifier,
    )
    return
  }

  val scanner = remember { BleScanner() }
  val devices = remember { mutableStateListOf<BleAdvertisement>() }
  var scanError by remember { mutableStateOf<String?>(null) }
  var meshOnlyChoice by remember { mutableStateOf(true) }
  val meshOnly = meshOnlyChoice || !developerMode

  LaunchedEffect(granted, meshOnly) {
    devices.clear()
    scanError = null
    if (!granted) return@LaunchedEffect
    try {
      scanner.advertisements.collect { adv ->
        if (meshOnly && !isMeshCoreName(adv.name)) return@collect
        if (devices.none { it.identifier == adv.identifier }) devices.add(adv)
      }
    } catch (c: kotlinx.coroutines.CancellationException) {
      // Tab switch, navigation, or user-initiated cancel — not a scan
      // failure. Suppress and re-throw for structured concurrency.
      throw c
    } catch (t: Throwable) {
      // Only show errors that aren't routine scan interruptions
      val msg = t.message?.lowercase() ?: ""
      val suppress = msg.contains("bluetooth") && (msg.contains("disabled") || msg.contains("off"))
      if (!suppress) {
        scanError = t.message
      }
      granted = checkGranted()
    }
  }

  BleScannerContent(
    rows = devices.map { BleDeviceRow(it.identifier, it.name, it.rssi) },
    busy = busy,
    meshOnly = meshOnly,
    onMeshOnlyChange = if (developerMode) ({ meshOnlyChoice = it }) else null,
    onPick = onConnect,
    modifier = modifier,
    scanError = scanError,
  )
}

/**
 * Whether the phone's Bluetooth is on, kept up to date. A device without a Bluetooth adapter counts
 * as on: turning it on is no help there, and the scan reports its own error.
 */
@Composable
private fun rememberBluetoothEnabled(): Boolean {
  val context = LocalContext.current
  fun isEnabled(): Boolean =
    context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled ?: true
  var enabled by remember { mutableStateOf(isEnabled()) }
  DisposableEffect(context) {
    val receiver =
      object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
          enabled = isEnabled()
        }
      }
    context.registerReceiver(
      receiver,
      IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
      Context.RECEIVER_EXPORTED,
    )
    enabled = isEnabled()
    onDispose { context.unregisterReceiver(receiver) }
  }
  return enabled
}
