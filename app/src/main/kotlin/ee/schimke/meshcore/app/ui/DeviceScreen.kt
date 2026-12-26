package ee.schimke.meshcore.app.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ee.schimke.meshcore.app.connection.ConnectionUiState
import ee.schimke.meshcore.app.di.LocalAppGraph
import ee.schimke.meshcore.app.ui.theme.SectionStates
import ee.schimke.meshcore.components.generated.resources.Res
import ee.schimke.meshcore.components.generated.resources.status_connection_failed
import ee.schimke.meshcore.components.generated.resources.title_connecting
import ee.schimke.meshcore.components.generated.resources.title_disconnecting
import ee.schimke.meshcore.components.generated.resources.title_retrying
import ee.schimke.meshcore.components.generated.resources.tools_unavailable
import ee.schimke.meshcore.components.ui.COMMANDS_CHANNEL_NAME
import ee.schimke.meshcore.components.ui.DeviceBody
import ee.schimke.meshcore.components.ui.LastMessageInfo
import ee.schimke.meshcore.core.model.ChannelInfo
import ee.schimke.meshcore.core.model.Contact
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** How long to wait for the start-up auto-reconnect before showing the device list instead. */
private const val AUTO_RECONNECT_GRACE_MS = 1_500L

/**
 * Waits [durationMs] of time on screen. Counting frames rather than using `delay` pauses the wait
 * while the app is in the background, and lets a rendered tour of the app get past it.
 */
private suspend fun awaitFramesFor(durationMs: Long) {
  val start = withFrameMillis { it }
  while (withFrameMillis { it } - start < durationMs) Unit
}

/**
 * Returns the existing commands channel, or creates one on the first empty slot. Returns the
 * [ChannelInfo] on success, null if no empty slot is available or the device rejects the command.
 */
private suspend fun ensureCommandsChannel(
  client: ee.schimke.meshcore.core.client.MeshCoreClient,
  currentChannels: List<ChannelInfo>,
): ChannelInfo? {
  // Already exists?
  currentChannels
    .firstOrNull { it.name == COMMANDS_CHANNEL_NAME }
    ?.let {
      return it
    }

  // Find the first unused slot (channels are indexed 0..maxChannels-1;
  // non-empty ones are in currentChannels).
  val usedIndices = currentChannels.map { it.index }.toSet()
  val maxCh = 8 // safe default; device will reject if out of range
  val freeSlot = (0 until maxCh).firstOrNull { it !in usedIndices } ?: return null

  val pskBytes = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
  return runCatching {
    client.setChannel(
      index = freeSlot,
      name = COMMANDS_CHANNEL_NAME,
      psk = kotlinx.io.bytestring.ByteString(pskBytes),
    )
    // After setChannel refreshes the client cache, find it
    client.channels.value.firstOrNull { it.name == COMMANDS_CHANNEL_NAME }
  }
    .getOrNull()
}

@Composable
fun DeviceScreen(
  onDisconnected: () -> Unit,
  developerMode: Boolean = false,
  onNavigateToContact: (Contact) -> Unit = {},
  onNavigateToChannel: (ChannelInfo) -> Unit = {},
  onNavigateToCommands: (ChannelInfo) -> Unit = {},
  onNavigateToSettings: (ChannelInfo) -> Unit = {},
  onOpenAppSettings: () -> Unit = {},
) {
  val controller = LocalAppGraph.current.connectionController
  val uiState by controller.state.collectAsStateWithLifecycle()

  // Track whether we've seen an active connection attempt so we
  // don't navigate to the scanner on the brief initial Idle before
  // auto-reconnect kicks in. Saved, so it survives a conversation being
  // opened on top of this screen.
  var hasEngaged by rememberSaveable { mutableStateOf(false) }

  LaunchedEffect(uiState) {
    when (uiState) {
      is ConnectionUiState.Connecting,
      is ConnectionUiState.Retrying,
      is ConnectionUiState.Failed,
      is ConnectionUiState.Connected -> hasEngaged = true
      is ConnectionUiState.Idle -> {
        // Auto-reconnect runs once per process, so on a relaunch into a live
        // process nothing may be coming: don't wait for it forever.
        if (!hasEngaged) awaitFramesFor(AUTO_RECONNECT_GRACE_MS)
        onDisconnected()
      }
    }
  }

  when (val s = uiState) {
    is ConnectionUiState.Connected ->
      ConnectedDevice(
        client = s.client,
        onDisconnect = { controller.cancel() },
        developerMode = developerMode,
        onNavigateToContact = onNavigateToContact,
        onNavigateToChannel = onNavigateToChannel,
        onNavigateToCommands = onNavigateToCommands,
        onNavigateToSettings = onNavigateToSettings,
        onOpenAppSettings = onOpenAppSettings,
      )
    is ConnectionUiState.Connecting ->
      DeviceStatusView(
        title = stringResource(Res.string.title_connecting),
        onCancel = { controller.cancel() },
        status =
          DeviceConnectStatus.Connecting(
            startedAtMs = s.startedAtMs,
            timeoutMs = s.timeoutMs,
            deviceLabel = s.deviceLabel,
          ),
      )
    is ConnectionUiState.Retrying -> {
      val waitingSinceMs = remember(s) { System.currentTimeMillis() }
      DeviceStatusView(
        title = stringResource(Res.string.title_retrying, s.attempt, s.maxAttempts),
        onCancel = { controller.cancel() },
        status =
          DeviceConnectStatus.Connecting(
            startedAtMs = waitingSinceMs,
            timeoutMs = s.nextRetryAtMs - waitingSinceMs,
            deviceLabel = s.deviceLabel,
            waitingToRetry = true,
          ),
      )
    }
    is ConnectionUiState.Failed ->
      DeviceStatusView(
        title = stringResource(Res.string.status_connection_failed),
        onCancel = { controller.dismissError() },
        status = DeviceConnectStatus.Failed(s.cause),
        onRetry = if (s.canRetry) ({ controller.retry() }) else null,
      )
    ConnectionUiState.Idle ->
      if (hasEngaged) {
        // Render the connecting shell transiently while we're
        // about to be popped by the LaunchedEffect above, so the
        // user never sees a flash of blank screen.
        DeviceStatusView(
          title = stringResource(Res.string.title_disconnecting),
          onCancel = { onDisconnected() },
          status =
            DeviceConnectStatus.Connecting(
              startedAtMs = System.currentTimeMillis() - 20_000L,
              timeoutMs = 20_000L,
            ),
        )
      } else {
        // Launching: nothing is known yet, so don't claim to be connecting.
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {}
      }
  }
}

/** Info about the most recent message, for the banner on the device screen. */
@Composable
private fun ConnectedDevice(
  client: ee.schimke.meshcore.core.client.MeshCoreClient,
  onDisconnect: () -> Unit,
  developerMode: Boolean,
  onNavigateToContact: (Contact) -> Unit,
  onNavigateToChannel: (ChannelInfo) -> Unit,
  onNavigateToCommands: (ChannelInfo) -> Unit,
  onNavigateToSettings: (ChannelInfo) -> Unit,
  onOpenAppSettings: () -> Unit,
) {
  val app = LocalAppGraph.current
  val controller = app.connectionController
  val repository = app.repository
  val prefs = app.themePreferences
  val self by client.selfInfo.collectAsStateWithLifecycle()
  val battery by client.battery.collectAsStateWithLifecycle()
  val radio by client.radio.collectAsStateWithLifecycle()
  val contacts by client.contacts.collectAsStateWithLifecycle()
  val channels by client.channels.collectAsStateWithLifecycle()
  val warnings by controller.warnings.collectAsStateWithLifecycle()
  val scope = rememberCoroutineScope()
  val toolsUnavailable = stringResource(Res.string.tools_unavailable)
  // Commands and Device settings both talk over the commands channel.
  fun openTool(navigate: (ChannelInfo) -> Unit) {
    scope.launch {
      val channel = ensureCommandsChannel(client, channels)
      if (channel != null) navigate(channel)
      else if (toolsUnavailable !in controller.warnings.value)
        controller.addWarning(toolsUnavailable)
    }
  }
  val deviceId by controller.connectedDeviceId.collectAsStateWithLifecycle()
  val sectionStates by
    remember(deviceId) {
        deviceId?.let { prefs.sectionStates(it) } ?: kotlinx.coroutines.flow.flowOf(SectionStates())
      }
      .collectAsStateWithLifecycle(initialValue = SectionStates())

  // If the client was seeded with cached data, contacts won't be empty
  // even before the fresh fetch — show a "refreshing" indicator instead
  // of a full loading spinner in that case.
  var contactsRefreshing by remember { mutableStateOf(true) }

  // Observe the latest message from the DB. This is populated immediately
  // (surviving navigation) and updates whenever the persister inserts a
  // new message, so no debounce or event-mapping needed.
  val latestEntity by
    remember(deviceId) {
        deviceId?.let { repository.observeLatestMessage(it) }
          ?: kotlinx.coroutines.flow.flowOf(null)
      }
      .collectAsStateWithLifecycle(initialValue = null)

  val lastMessage = latestEntity?.let { entity ->
    when (entity.kind) {
      ee.schimke.meshcore.data.entity.MessageKind.DM -> {
        val keyHex = entity.contactPublicKeyHex ?: ""
        val contact = contacts.firstOrNull { it.publicKey.toHex() == keyHex }
        LastMessageInfo.Dm(
          contactKeyHex = keyHex,
          contactName = contact?.name,
          text = entity.text,
          snr = entity.snr ?: 0,
        )
      }
      ee.schimke.meshcore.data.entity.MessageKind.CHANNEL -> {
        val ch = channels.firstOrNull { it.index == entity.channelIndex }
        LastMessageInfo.Channel(
          channelIndex = entity.channelIndex ?: 0,
          channelName = ch?.name?.ifBlank { null },
          sender = entity.senderName,
          text = entity.text,
          snr = entity.snr ?: 0,
        )
      }
    }
  }

  LaunchedEffect(client) {
    contactsRefreshing = true
    runCatching { client.getContacts() }
    contactsRefreshing = false
    runCatching { client.syncMessages() }
  }

  // MessagesWaiting is drained by the connection (AndroidConnectionSideEffects), so it is
  // handled with or without this screen.

  DeviceBody(
    self = self,
    battery = battery,
    radio = radio,
    contacts = contacts,
    contactsLoading = contactsRefreshing && contacts.isEmpty(),
    contactsRefreshing = contactsRefreshing && contacts.isNotEmpty(),
    channels = channels,
    sectionStates = sectionStates,
    onSectionExpandedChange = { section, expanded ->
      val id = deviceId ?: return@DeviceBody
      scope.launch { prefs.setSectionExpanded(id, section, expanded) }
    },
    lastMessage = lastMessage,
    onLastMessageClick = { info ->
      when (info) {
        is LastMessageInfo.Dm -> {
          val contact = contacts.firstOrNull { it.publicKey.toHex() == info.contactKeyHex }
          if (contact != null) onNavigateToContact(contact)
        }
        is LastMessageInfo.Channel -> {
          val ch = channels.firstOrNull { it.index == info.channelIndex }
          if (ch != null) onNavigateToChannel(ch)
        }
      }
    },
    onContactClick = onNavigateToContact,
    onChannelClick = onNavigateToChannel,
    onCommandsClick = { openTool(onNavigateToCommands) },
    onSettingsClick = { openTool(onNavigateToSettings) },
    onAppSettingsClick = onOpenAppSettings,
    onDisconnect = onDisconnect,
    developerMode = developerMode,
    warnings = warnings,
    onDismissWarning = { controller.dismissWarning(it) },
  )
}
