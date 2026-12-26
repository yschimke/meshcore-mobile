package ee.schimke.meshcore.app.ui

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ee.schimke.meshcore.app.connection.ConnectionUiState
import ee.schimke.meshcore.app.di.LocalAppGraph
import ee.schimke.meshcore.components.generated.resources.Res
import ee.schimke.meshcore.components.generated.resources.contact_type_repeater
import ee.schimke.meshcore.components.generated.resources.contact_type_room
import ee.schimke.meshcore.components.ui.ChatBody
import ee.schimke.meshcore.components.ui.ChatMessage
import ee.schimke.meshcore.components.ui.MessageStatus
import ee.schimke.meshcore.components.ui.summaryLabel
import ee.schimke.meshcore.core.model.ContactType
import ee.schimke.meshcore.data.entity.MessageDirection
import ee.schimke.meshcore.data.entity.MessageStatus as DbMessageStatus
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

private const val TAG = "MeshSend"

@Composable
fun ContactChatScreen(
  publicKeyHex: String,
  onBack: () -> Unit,
) {
  val app = LocalAppGraph.current
  val controller = app.connectionController
  val repository = app.repository
  val uiState by controller.state.collectAsStateWithLifecycle()
  val deviceId = controller.connectedDeviceId.collectAsStateWithLifecycle().value
  val client = (uiState as? ConnectionUiState.Connected)?.client

  val contacts by
    client?.contacts?.collectAsStateWithLifecycle() ?: remember { mutableStateOf(emptyList()) }
  // toHex() allocates per contact, so only re-run the lookup when the list or key changes, not on
  // every draft keystroke.
  val contact =
    remember(contacts, publicKeyHex) {
      contacts.firstOrNull { it.publicKey.toHex() == publicKeyHex }
    }
  val contactName = contact?.name ?: publicKeyHex.take(12)
  val requiresLogin = contact?.type == ContactType.ROOM || contact?.type == ContactType.REPEATER

  // Login state for rooms/repeaters. Kept for the connection, so reopening a room doesn't ask
  // again.
  val loggedInContacts by controller.loggedInContacts.collectAsStateWithLifecycle()
  val loggedIn = publicKeyHex in loggedInContacts
  var loginDialogState by remember { mutableStateOf<LoginDialogState?>(null) }
  val scope = rememberCoroutineScope()

  // Show login dialog on first visit for rooms/repeaters
  LaunchedEffect(requiresLogin) {
    if (requiresLogin && !loggedIn && loginDialogState == null) {
      loginDialogState = LoginDialogState.Prompting()
    }
  }

  // Sync messages after successful login
  LaunchedEffect(loggedIn) {
    if (loggedIn && client != null) {
      runCatching { client.syncMessages() }
    }
  }

  // Login dialog
  if (loginDialogState != null && contact != null) {
    LoginDialog(
      contactName = contactName,
      contactType =
        if (contact.type == ContactType.ROOM) stringResource(Res.string.contact_type_room)
        else stringResource(Res.string.contact_type_repeater),
      state = loginDialogState!!,
      onLogin = { password ->
        loginDialogState = LoginDialogState.Authenticating
        scope.launch {
          val result = runCatching {
            client?.login(contact.publicKey, password) ?: error("Not connected")
          }
          if (result.isSuccess) {
            controller.markLoggedIn(publicKeyHex)
            loginDialogState = null
            Log.d(TAG, "Login success for ${publicKeyHex.take(12)}")
          } else {
            Log.w(
              TAG,
              "Login failed for ${publicKeyHex.take(12)}: ${result.exceptionOrNull()?.message}",
            )
            loginDialogState =
              LoginDialogState.Prompting(
                errorMessage = "Login failed. Check the password and try again.",
              )
          }
        }
      },
      onDismiss = {
        loginDialogState = null
        onBack()
      },
    )
  }

  // Read messages from Room (includes both sent and received, persisted across restarts). The Flow
  // is remembered: a new Room Flow per recomposition restarts collectAsState's collector and
  // re-runs the query on every draft keystroke.
  val dbMessages by
    remember(repository, deviceId, publicKeyHex) {
        deviceId?.let { repository.observeDms(it, publicKeyHex) }
          ?: kotlinx.coroutines.flow.flowOf(emptyList())
      }
      .collectAsStateWithLifecycle(initialValue = emptyList())

  // Collected only while the screen is visible, so a message that arrives in the background stays
  // unread until the user comes back to it.
  val lastUnread = dbMessages.lastOrNull { !it.isRead }?.rowId
  LaunchedEffect(deviceId, publicKeyHex, lastUnread) {
    if (lastUnread != null) deviceId?.let { repository.markDmsRead(it, publicKeyHex) }
  }

  val messages =
    remember(dbMessages, contactName) {
      dbMessages.map { entity ->
        ChatMessage(
          id = "msg-${entity.rowId}",
          senderName = if (entity.direction == MessageDirection.RECEIVED) contactName else null,
          text = entity.text,
          timestamp = Instant.fromEpochMilliseconds(entity.timestampEpochMs),
          snr = entity.snr,
          isMine = entity.direction == MessageDirection.SENT,
          status =
            when (entity.status) {
              DbMessageStatus.SENDING -> MessageStatus.Sending
              DbMessageStatus.SENT -> MessageStatus.Sent
              DbMessageStatus.CONFIRMED -> MessageStatus.Confirmed
              DbMessageStatus.FAILED -> MessageStatus.Failed
            },
        )
      }
    }

  var draft by rememberSaveable { mutableStateOf("") }
  val chatEnabled = client != null && contact != null && (!requiresLogin || loggedIn)

  val subtitle = contact?.summaryLabel()

  /** Send (or re-send) a direct message. It shows as "Sending" until the radio accepts it. */
  fun doSend(text: String, timestamp: Instant, existingRowId: Long? = null) {
    val c = client ?: return
    val recipient = contact ?: return
    val did = deviceId ?: return
    // Not the screen's scope: leaving mid-send must not strand the message as "Sending".
    app.applicationScope.launch {
      val rowId =
        if (existingRowId != null) {
          repository.updateMessageStatus(existingRowId, DbMessageStatus.SENDING)
          existingRowId
        } else {
          repository.insertSentDm(
            deviceId = did,
            contactKeyHex = publicKeyHex,
            text = text,
            timestamp = timestamp,
            ackHash = null,
            status = DbMessageStatus.SENDING,
          )
        }
      val result = runCatching {
        c.sendText(recipient = recipient.publicKey, text = text, timestamp = timestamp)
      }
      if (result.isFailure) {
        Log.e(TAG, "DM send failed: ${result.exceptionOrNull()?.message}", result.exceptionOrNull())
        repository.updateMessageStatus(rowId, DbMessageStatus.FAILED)
      } else {
        val ack = result.getOrNull()
        Log.d(TAG, "DM send ok: ackHash=${ack?.ackHash} flood=${ack?.isFlood}")
        repository.updateMessageStatusAndAck(rowId, DbMessageStatus.SENT, ack?.ackHash)
      }
    }
  }

  ChatBody(
    title = contactName,
    subtitle = subtitle,
    messages = messages,
    draft = draft,
    onDraftChange = { draft = it },
    onSend = {
      val text = draft.trim()
      if (text.isNotBlank() && client != null && contact != null && deviceId != null) {
        draft = ""
        val now = Clock.System.now()
        Log.d(TAG, "DM sending to ${publicKeyHex.take(12)}: '$text'")
        doSend(text, now)
      } else {
        Log.w(
          TAG,
          "DM send guard: blank=${text.isBlank()} client=${client != null} contact=${contact != null} deviceId=$deviceId",
        )
      }
    },
    onBack = onBack,
    inputEnabled = chatEnabled,
    onRetry =
      if (chatEnabled) {
        { msg ->
          msg.id.removePrefix("msg-").toLongOrNull()?.let { rowId ->
            doSend(msg.text, msg.timestamp, existingRowId = rowId)
          }
        }
      } else null,
  )
}
