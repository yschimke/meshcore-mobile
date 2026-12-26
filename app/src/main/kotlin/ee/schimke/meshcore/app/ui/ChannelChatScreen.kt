package ee.schimke.meshcore.app.ui

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ee.schimke.meshcore.app.connection.ConnectionUiState
import ee.schimke.meshcore.app.di.LocalAppGraph
import ee.schimke.meshcore.components.generated.resources.Res
import ee.schimke.meshcore.components.generated.resources.channel_index
import ee.schimke.meshcore.components.ui.ChatBody
import ee.schimke.meshcore.components.ui.ChatMessage
import ee.schimke.meshcore.components.ui.MessageStatus
import ee.schimke.meshcore.data.entity.MessageDirection
import ee.schimke.meshcore.data.entity.MessageStatus as DbMessageStatus
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

private const val TAG = "MeshSend"

@Composable
fun ChannelChatScreen(
  channelIndex: Int,
  onBack: () -> Unit,
) {
  val app = LocalAppGraph.current
  val controller = app.connectionController
  val repository = app.repository
  val uiState by controller.state.collectAsStateWithLifecycle()
  val deviceId = controller.connectedDeviceId.collectAsStateWithLifecycle().value
  val client = (uiState as? ConnectionUiState.Connected)?.client

  val channels by
    client?.channels?.collectAsStateWithLifecycle() ?: remember { mutableStateOf(emptyList()) }
  val channel = channels.firstOrNull { it.index == channelIndex }
  val channelName = channel?.name?.ifBlank { null } ?: "Channel $channelIndex"
  val selfName = client?.selfInfo?.collectAsStateWithLifecycle()?.value?.name

  // Read messages from Room. The Flow is remembered: a new Room Flow per recomposition restarts
  // collectAsState's collector and re-runs the query on every draft keystroke.
  val dbMessages by
    remember(repository, deviceId, channelIndex) {
        deviceId?.let { repository.observeChannelMessages(it, channelIndex) }
          ?: kotlinx.coroutines.flow.flowOf(emptyList())
      }
      .collectAsStateWithLifecycle(initialValue = emptyList())

  // Collected only while the screen is visible, so a message that arrives in the background stays
  // unread until the user comes back to it.
  val lastUnread = dbMessages.lastOrNull { !it.isRead }?.rowId
  LaunchedEffect(deviceId, channelIndex, lastUnread) {
    if (lastUnread != null) deviceId?.let { repository.markChannelRead(it, channelIndex) }
  }

  val messages =
    remember(dbMessages, selfName) {
      dbMessages.map { entity ->
        val isMine =
          entity.direction == MessageDirection.SENT ||
            (selfName != null && entity.senderName == selfName)
        ChatMessage(
          id = "msg-${entity.rowId}",
          senderName = if (!isMine) entity.senderName else null,
          text = entity.text,
          timestamp = Instant.fromEpochMilliseconds(entity.timestampEpochMs),
          snr = entity.snr,
          isMine = isMine,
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

  /** Send (or re-send) a channel message. Returns the DB row ID. */
  fun doSend(text: String, timestamp: Instant, existingRowId: Long? = null) {
    val c = client ?: return
    val did = deviceId ?: return
    // Not the screen's scope: leaving mid-send must not strand the message as "Sending".
    app.applicationScope.launch {
      // Insert placeholder immediately (or mark existing row as sending)
      val rowId =
        if (existingRowId != null) {
          repository.updateMessageStatus(existingRowId, DbMessageStatus.SENDING)
          existingRowId
        } else {
          repository.insertSentChannelMessage(
            deviceId = did,
            channelIndex = channelIndex,
            senderName = selfName,
            text = text,
            timestamp = timestamp,
            ackHash = null,
            status = DbMessageStatus.SENDING,
          )
        }

      val result = runCatching {
        c.sendChannelText(
          channelIdx = channelIndex,
          text = text,
          timestamp = timestamp,
        )
      }
      if (result.isFailure) {
        Log.e(
          TAG,
          "Channel send failed: ${result.exceptionOrNull()?.message}",
          result.exceptionOrNull(),
        )
        repository.updateMessageStatus(rowId, DbMessageStatus.FAILED)
      } else {
        val ack = result.getOrNull()
        Log.d(TAG, "Channel send ok: ackHash=${ack?.ackHash} flood=${ack?.isFlood}")
        repository.updateMessageStatusAndAck(rowId, DbMessageStatus.SENT, ack?.ackHash)
      }
    }
  }

  ChatBody(
    title = channelName,
    subtitle = stringResource(Res.string.channel_index, channelIndex),
    messages = messages,
    draft = draft,
    onDraftChange = { draft = it },
    onSend = {
      val text = draft.trim()
      if (text.isNotBlank() && client != null && deviceId != null) {
        draft = ""
        val now = Clock.System.now()
        Log.d(TAG, "Channel[$channelIndex] sending: '$text'")
        doSend(text, now)
      } else {
        Log.w(
          TAG,
          "Channel send guard: blank=${text.isBlank()} client=${client != null} deviceId=$deviceId",
        )
      }
    },
    onBack = onBack,
    inputEnabled = client != null,
    onRetry = { msg ->
      // Extract the DB row ID from the ChatMessage id ("msg-123" → 123)
      msg.id.removePrefix("msg-").toLongOrNull()?.let { rowId ->
        doSend(msg.text, msg.timestamp, existingRowId = rowId)
      }
    },
  )
}
