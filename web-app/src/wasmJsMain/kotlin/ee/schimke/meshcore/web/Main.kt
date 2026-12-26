@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package ee.schimke.meshcore.web

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.ComposeViewport
import ee.schimke.meshcore.components.ui.MeshcoreClientApp
import ee.schimke.meshcore.components.ui.StoredChatHistory
import ee.schimke.meshcore.components.ui.UsbConnectPanel
import ee.schimke.meshcore.components.ui.UsbRadio
import ee.schimke.meshcore.components.ui.theme.MeshcoreTheme
import ee.schimke.meshcore.core.manager.ManagerState
import ee.schimke.meshcore.core.manager.MeshCoreManager
import ee.schimke.meshcore.transport.webserial.SerialPort
import ee.schimke.meshcore.transport.webserial.SerialPortRequest
import ee.schimke.meshcore.transport.webserial.WebSerial
import ee.schimke.meshcore.transport.webserial.WebSerialTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun main() {
  ComposeViewport(viewportContainerId = "app", configure = { enableBrowserWindowInsets = true }) {
    val manager = remember { MeshCoreManager() }
    // The port of the connection in progress, recorded with the radio once it connects.
    var port by remember { mutableStateOf<SerialPort?>(null) }
    LaunchedEffect(manager) {
      var connected = false
      manager.state.collect { state ->
        // Disconnected on purpose, unlike a reload or an unplugged radio.
        if (connected && state is ManagerState.Idle) LastConnection.clear()
        connected = state is ManagerState.Connected
        val client = (state as? ManagerState.Connected)?.client ?: return@collect
        val self = client.selfInfo.filterNotNull().first()
        LastConnection.set(self.publicKey.toHex())
        try {
          RadioStore.remember(
            SavedRadio(
              publicKey = self.publicKey.toHex(),
              name = self.name,
              usbVendorId = port?.usbVendorId,
              usbProductId = port?.usbProductId,
              lastConnectedMs = nowMs(),
            ),
          )
        } catch (e: CancellationException) {
          throw e
        } catch (_: Exception) {
          // The list is a convenience; a failed save never blocks the connection.
        }
      }
    }
    val state by manager.state.collectAsState()
    val client = (state as? ManagerState.Connected)?.client
    val history =
      remember(client) {
        // The handshake that connects a client also reads its identity.
        client?.selfInfo?.value?.let { self ->
          StoredChatHistory(BrowserStorage, self.publicKey.toHex(), self.name)
        }
      }
    // Only a page that has just loaded resumes the connection it had before.
    var resume by remember { mutableStateOf(true) }
    MeshcoreTheme {
      MeshcoreClientApp(
        manager,
        history = history,
        onChatOpenChange = BrowserBack::chatOpenChanged,
        closeChatRequests = BrowserBack.requests,
      ) { busy ->
        SerialConnectPanel(
          manager = manager,
          busy = busy,
          lost = state is ManagerState.Failed,
          resume = { resume.also { resume = false } },
          onPort = { port = it },
        )
      }
    }
  }
}

@Composable
private fun SerialConnectPanel(
  manager: MeshCoreManager,
  busy: Boolean,
  lost: Boolean,
  resume: () -> Boolean,
  onPort: (SerialPort) -> Unit,
) {
  val scope = rememberCoroutineScope()
  var selecting by remember { mutableStateOf(false) }
  var error by remember { mutableStateOf<String?>(null) }
  var radios by remember { mutableStateOf<List<SavedRadio>>(emptyList()) }
  var granted by remember { mutableStateOf<List<SerialPort>>(emptyList()) }
  fun connect(port: SerialPort?, request: () -> SerialPortRequest) {
    error = null
    selecting = true
    // Browser permission must be requested during this user gesture.
    val pending = if (port == null) request() else null
    scope.launch {
      try {
        val chosen = port ?: pending!!.awaitPort() ?: return@launch
        onPort(chosen)
        manager.connect(WebSerialTransport(chosen.connection()))
      } catch (e: CancellationException) {
        withContext(NonCancellable) { manager.disconnect() }
        throw e
      } catch (e: Exception) {
        withContext(NonCancellable) { manager.disconnect() }
        error =
          "Could not connect. Check that no other app or tab is using the radio, and that it runs " +
            "MeshCore companion firmware for USB."
      } finally {
        selecting = false
      }
    }
  }
  // A port this browser already granted with the same USB ids opens without a picker, but only when
  // no other saved radio shares those ids: otherwise the port could be the other radio. Port grants
  // never leave the browser.
  fun grantedPort(radio: SavedRadio): SerialPort? {
    if (radio.usbVendorId == null) return null
    val ambiguous = radios.any {
      it.publicKey != radio.publicKey &&
        it.usbVendorId == radio.usbVendorId &&
        it.usbProductId == radio.usbProductId
    }
    if (ambiguous) return null
    return granted.singleOrNull {
      it.usbVendorId == radio.usbVendorId && it.usbProductId == radio.usbProductId
    }
  }
  suspend fun refreshGranted() {
    granted = runCatching { WebSerial.grantedPorts() }.getOrDefault(emptyList())
  }
  fun reconnectLast() {
    if (selecting) return
    val radio = radios.find { it.publicKey == LastConnection.get() } ?: return
    grantedPort(radio)?.let { port -> connect(port) { error("A granted port needs no picker") } }
  }
  LaunchedEffect(Unit) {
    // Reloaded each time this panel shows, so radios added from another browser appear.
    radios = runCatching { RadioStore.load() }.getOrDefault(emptyList())
    refreshGranted()
    if (resume()) reconnectLast()
  }
  DisposableEffect(Unit) {
    val listener = WebSerial.onPortPluggedIn {
      scope.launch {
        refreshGranted()
        reconnectLast()
      }
    }
    onDispose { listener.close() }
  }
  UsbConnectPanel(
    supported = WebSerial.isSupported,
    busy = busy || selecting,
    error =
      error ?: "The radio was disconnected. Plug it back in to reconnect.".takeIf { lost && !busy },
    radios = radios.map { UsbRadio(it.publicKey, it.name) },
    onConnect = { connect(null) { WebSerial.requestPort() } },
    onConnectRadio = { row ->
      val radio = radios.first { it.publicKey == row.key }
      // Without a port to reuse, the picker is narrowed to the radio's USB ids.
      connect(grantedPort(radio)) { WebSerial.requestPort(radio.usbVendorId, radio.usbProductId) }
    },
    onForget = { row ->
      StoredChatHistory.delete(BrowserStorage, row.key)
      scope.launch { radios = runCatching { RadioStore.forget(row.key) }.getOrDefault(radios) }
    },
  )
}
