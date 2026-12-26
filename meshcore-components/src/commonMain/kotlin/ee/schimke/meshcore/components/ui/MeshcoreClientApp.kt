@file:OptIn(
  androidx.compose.material3.ExperimentalMaterial3Api::class,
  androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi::class,
)

package ee.schimke.meshcore.components.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ee.schimke.meshcore.app.ui.LoginDialog
import ee.schimke.meshcore.app.ui.LoginDialogState
import ee.schimke.meshcore.components.ui.theme.Section
import ee.schimke.meshcore.components.ui.theme.SectionStates
import ee.schimke.meshcore.core.client.MeshCoreClient
import ee.schimke.meshcore.core.manager.ManagerState
import ee.schimke.meshcore.core.manager.MeshCoreManager
import ee.schimke.meshcore.core.model.Contact
import ee.schimke.meshcore.core.model.ContactType
import ee.schimke.meshcore.core.model.MeshEvent
import ee.schimke.meshcore.core.model.PublicKey
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Shared application content. Hosts supply permission-aware transport construction. [developerMode]
 * enables the developer-only tools (the Commands console).
 *
 * A host with its own Back (a browser) learns through [onChatOpenChange] when there is a
 * conversation to close, and asks for that with [closeChatRequests]. [connectionContent] shows its
 * own connection errors.
 */
@Composable
fun MeshcoreClientApp(
  manager: MeshCoreManager,
  connect: (suspend (String, Int) -> Unit)? = null,
  developerMode: Boolean = false,
  history: ChatHistoryStore? = null,
  defaultHost: String = "192.168.1.10",
  defaultPort: Int = 5000,
  onChatOpenChange: (Boolean) -> Unit = {},
  closeChatRequests: Flow<Unit> = emptyFlow(),
  connectionContent: (@Composable (Boolean) -> Unit)? = null,
) {
  require(connect != null || connectionContent != null) { "A connection panel is required" }
  val state by manager.state.collectAsState()
  val scope = rememberCoroutineScope()
  var error by remember { mutableStateOf<String?>(null) }
  val client = (state as? ManagerState.Connected)?.client
  if (client == null) {
    Scaffold(topBar = { TopAppBar(title = { Text("MeshCore") }) }) { padding ->
      Column(
        Modifier.fillMaxSize()
          .padding(padding)
          .verticalScroll(rememberScrollState())
          .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        Text("Connect to your companion radio", style = MaterialTheme.typography.headlineSmall)
        if (connectionContent != null) connectionContent(state is ManagerState.Connecting)
        else
          TcpConnectPanel(
            busy = state is ManagerState.Connecting,
            defaultHost = defaultHost,
            defaultPort = defaultPort,
            onConnect = { host, port ->
              scope.launch {
                error = null
                try {
                  requireNotNull(connect)(host, port)
                } catch (e: CancellationException) {
                  throw e
                } catch (e: Exception) {
                  error = e.message ?: "Connection failed"
                }
              }
            },
            modifier = Modifier.widthIn(max = 560.dp),
          )
        if (connectionContent == null)
          (error ?: (state as? ManagerState.Failed)?.cause?.message)?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
          }
      }
    }
    return
  }
  key(client) {
    ConnectedMeshcoreApp(
      client,
      manager::requestDisconnect,
      developerMode,
      history,
      onChatOpenChange,
      closeChatRequests,
    )
  }
}

@Composable
private fun ConnectedMeshcoreApp(
  client: MeshCoreClient,
  disconnect: () -> Unit,
  developerMode: Boolean,
  history: ChatHistoryStore?,
  onChatOpenChange: (Boolean) -> Unit,
  closeChatRequests: Flow<Unit>,
) {
  val self by client.selfInfo.collectAsState()
  val battery by client.battery.collectAsState()
  val radio by client.radio.collectAsState()
  val contacts by client.contacts.collectAsState()
  val channels by client.channels.collectAsState()
  var search by rememberSaveable { mutableStateOf<String?>(null) }
  var sections by remember { mutableStateOf(SectionStates()) }
  val navigator = rememberListDetailPaneScaffoldNavigator<ChatDestination>()
  var error by remember { mutableStateOf<String?>(null) }
  val messageSync = remember(client) { Mutex() }
  val sentByConversation = remember(client) { mutableMapOf<String, MutableList<ChatMessage>>() }
  val authenticated = remember(client) { mutableStateListOf<String>() }
  var loginContact by remember(client) { mutableStateOf<Contact?>(null) }
  var loginState by
    remember(client) { mutableStateOf<LoginDialogState>(LoginDialogState.Prompting()) }
  val scope = rememberCoroutineScope()
  val chatOpen = navigator.currentDestination?.contentKey != null
  val currentOnChatOpenChange by rememberUpdatedState(onChatOpenChange)
  LaunchedEffect(chatOpen) { currentOnChatOpenChange(chatOpen) }
  DisposableEffect(Unit) { onDispose { currentOnChatOpenChange(false) } }
  LaunchedEffect(closeChatRequests) {
    closeChatRequests.collect {
      if (navigator.currentDestination?.contentKey != null) navigator.closeChat()
    }
  }
  LaunchedEffect(client, history) {
    if (history == null) return@LaunchedEffect
    try {
      combine(client.directMessages, client.channelMessages) { direct, channel ->
          direct to channel
        }
        .collect { (direct, channel) ->
          direct.values.flatten().forEach { history.receive(it) }
          channel.values.flatten().forEach { history.receive(it) }
        }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      error = "Could not save conversation history. Reconnect to try again."
    }
  }
  fun openChat(destination: ChatDestination) {
    scope.launch { navigator.openChat(destination) }
  }
  loginContact?.let { contact ->
    key(contact.publicKey) {
      LoginDialog(
        contactName = contact.name,
        contactType = if (contact.type == ContactType.ROOM) "room" else "repeater",
        state = loginState,
        onLogin = { password ->
          loginState = LoginDialogState.Authenticating
          scope.launch {
            try {
              client.login(contact.publicKey, password)
              authenticated.add(contact.publicKey.toHex())
              loginContact = null
              openChat(ChatDestination.Contact(contact.publicKey.toHex(), contact.name))
              messageSync.withLock { client.syncMessages() }
            } catch (e: CancellationException) {
              throw e
            } catch (e: Exception) {
              if (loginContact != null)
                loginState =
                  LoginDialogState.Prompting("Login failed. Check the password and try again.")
              else error = "Could not refresh messages."
            }
          }
        },
        onDismiss = { loginContact = null },
      )
    }
  }
  LaunchedEffect(client) {
    try {
      client.getContacts()
      client.getChannels()
      messageSync.withLock { client.syncMessages() }
      client.getBatteryAndStorage()
      client.getRadioSettings()
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      error = e.message ?: "Could not refresh radio"
    }
  }
  LaunchedEffect(client) {
    // Buffer after filtering so draining a large queue never blocks the event reader.
    client.events
      .filter { it == MeshEvent.MessagesWaiting }
      .buffer(Channel.CONFLATED)
      .collect {
        try {
          messageSync.withLock { client.syncMessages() }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          error = e.message ?: "Could not receive messages"
        }
      }
  }
  val device: @Composable () -> Unit = {
    DeviceBody(
      self = self,
      battery = battery,
      radio = radio,
      contacts = contacts,
      channels = channels,
      sectionStates = sections,
      search = search,
      onSearchChange = { search = it },
      onSectionExpandedChange = { section, expanded ->
        sections =
          when (section) {
            Section.CHANNELS -> sections.copy(channelsExpanded = expanded)
            Section.CONTACTS -> sections.copy(contactsExpanded = expanded)
            Section.ROOMS -> sections.copy(roomsExpanded = expanded)
            Section.REPEATERS -> sections.copy(repeatersExpanded = expanded)
            Section.SENSORS -> sections.copy(sensorsExpanded = expanded)
          }
      },
      onCommandsClick = {
        val commands = channels.firstOrNull { it.name == COMMANDS_CHANNEL_NAME }
        if (commands == null) error = "The companion radio has no commands channel."
        else openChat(ChatDestination.Channel(commands.index, "Commands"))
      },
      // Device settings (buzzer) are Android-only; there is no desktop/web settings screen.
      onSettingsClick = null,
      onDisconnect = disconnect,
      developerMode = developerMode,
      warnings = listOfNotNull(error),
      onDismissWarning = { error = null },
      onContactClick = { contact ->
        if (
          contact.type in setOf(ContactType.ROOM, ContactType.REPEATER) &&
            contact.publicKey.toHex() !in authenticated
        ) {
          loginContact = contact
          loginState = LoginDialogState.Prompting()
        } else openChat(ChatDestination.Contact(contact.publicKey.toHex(), contact.name))
      },
      onChannelClick = { openChat(ChatDestination.Channel(it.index, it.name)) },
    )
  }
  MeshcoreListDetail(
    navigator = navigator,
    list = device,
    detail = { destination ->
      val closeChat: () -> Unit = { scope.launch { navigator.closeChat() } }
      when (destination) {
        is ChatDestination.Contact ->
          MeshcoreChat(
            client,
            destination.name,
            sendScope = scope,
            contactKey = destination.key,
            sent =
              sentByConversation.getOrPut("contact-${destination.key}") { mutableStateListOf() },
            onBack = closeChat,
            history = history,
          )
        is ChatDestination.Channel ->
          MeshcoreChat(
            client,
            destination.name,
            sendScope = scope,
            channelIndex = destination.index,
            sent =
              sentByConversation.getOrPut("channel-${destination.index}") { mutableStateListOf() },
            onBack = closeChat,
            history = history,
          )
      }
    },
  )
}

@Composable
private fun MeshcoreChat(
  client: MeshCoreClient,
  title: String,
  sent: MutableList<ChatMessage>,
  sendScope: CoroutineScope,
  contactKey: String? = null,
  channelIndex: Int? = null,
  onBack: () -> Unit,
  history: ChatHistoryStore?,
) {
  val direct by client.directMessages.collectAsState()
  val channel by client.channelMessages.collectAsState()
  val self by client.selfInfo.collectAsState()
  var draft by rememberSaveable(contactKey, channelIndex) { mutableStateOf("") }
  val destination =
    remember(contactKey, channelIndex, title) {
      if (channelIndex != null) ChatDestination.Channel(channelIndex, title)
      else ChatDestination.Contact(requireNotNull(contactKey), title)
    }
  var persistingSend by remember { mutableStateOf(false) }
  var sendError by remember { mutableStateOf<String?>(null) }
  val stored =
    remember(history, destination) {
        history?.messages(destination)?.catch { error ->
          if (error is CancellationException) throw error
          sendError = "Could not load conversation history. Reconnect to try again."
          emit(emptyList())
        }
      }
      ?.collectAsState(emptyList())
      ?.value
      .orEmpty()
  val sending =
    persistingSend ||
      sent.any { it.status == MessageStatus.Sending } ||
      stored.any { it.status == MessageStatus.Sending }
  // Cached so a draft keystroke doesn't rebuild and re-sort the whole history: rebuilding also
  // gives every ChatMessage a new identity, so each visible bubble would recompose per keystroke.
  val received =
    remember(channel, direct, channelIndex, contactKey, title, history, stored) {
      if (history != null) stored.filter { !it.isMine }
      else if (channelIndex != null) {
        channel[channelIndex].orEmpty().mapIndexed { index, m ->
          ChatMessage("channel-$index-${m.timestamp}", m.sender, m.text, m.timestamp, m.snr, false)
        }
      } else {
        direct.entries
          .filter { (key, _) ->
            contactKey?.startsWith(key) == true || key.startsWith(contactKey.orEmpty())
          }
          .flatMap { it.value }
          .mapIndexed { index, m ->
            ChatMessage("direct-$index-${m.timestamp}", title, m.text, m.timestamp, m.snr, false)
          }
      }
    }
  val selfName = self?.name
  // derivedStateOf because `sent` is a snapshot list mutated in place: the merge re-runs when it
  // changes, but not when only the draft does.
  val messages by
    remember(received, sent, selfName, channelIndex, history, stored) {
      derivedStateOf {
        mergeChatHistory(
          received,
          if (history == null) sent else stored.filter { it.isMine },
          selfName = selfName,
          dedupeEchoes = channelIndex != null,
        )
      }
    }
  ChatBody(
    title = title,
    messages = messages,
    draft = draft,
    onDraftChange = { draft = it },
    onBack = onBack,
    inputEnabled = !sending,
    subtitle = sendError,
    onSend = {
      if (draft.isNotBlank() && !sending) {
        val text = draft.trim()
        val timestamp = Clock.System.now()
        val message =
          ChatMessage(
            "sent-$timestamp",
            null,
            text,
            timestamp,
            isMine = true,
            status = MessageStatus.Sending,
          )
        if (history == null) sent.add(message)
        persistingSend = true
        sendError = null
        sendScope.launch {
          var storedId: Long? = null
          try {
            storedId = history?.sending(destination, message)
            draft = ""
            if (channelIndex != null) client.sendChannelText(channelIndex, text, timestamp)
            else client.sendText(PublicKey.fromHex(requireNotNull(contactKey)), text, timestamp)
            storedId?.let { history?.updateStatus(it, MessageStatus.Sent) }
            val index = sent.indexOfFirst { it.id == message.id }
            if (index >= 0) sent[index] = message.copy(status = MessageStatus.Sent)
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            storedId?.let { runCatching { history?.updateStatus(it, MessageStatus.Failed) } }
            sendError = "Message could not be sent."
            val index = sent.indexOfFirst { it.id == message.id }
            if (index >= 0) sent[index] = message.copy(status = MessageStatus.Failed)
          } finally {
            persistingSend = false
          }
        }
      }
    },
  )
}
