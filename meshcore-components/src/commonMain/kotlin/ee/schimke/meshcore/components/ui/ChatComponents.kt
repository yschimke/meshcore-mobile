package ee.schimke.meshcore.components.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import ee.schimke.meshcore.components.generated.resources.Res
import ee.schimke.meshcore.components.generated.resources.cd_send
import ee.schimke.meshcore.components.generated.resources.chat_empty
import ee.schimke.meshcore.components.generated.resources.chat_hint_message
import ee.schimke.meshcore.components.generated.resources.chat_not_connected
import ee.schimke.meshcore.components.generated.resources.chat_status_delivered
import ee.schimke.meshcore.components.generated.resources.chat_status_failed
import ee.schimke.meshcore.components.generated.resources.chat_status_failed_retry
import ee.schimke.meshcore.components.generated.resources.chat_status_sending
import ee.schimke.meshcore.components.generated.resources.chat_status_sent
import ee.schimke.meshcore.components.generated.resources.chat_too_long
import ee.schimke.meshcore.components.ui.icons.MeshIcons
import ee.schimke.meshcore.core.protocol.MeshCoreConstants
import kotlin.time.Instant
import org.jetbrains.compose.resources.stringResource

/** Presentation model for a single chat message. */
data class ChatMessage(
  val id: String,
  val senderName: String?,
  val text: String,
  val timestamp: Instant,
  val snr: Int? = null,
  val isMine: Boolean,
  val status: MessageStatus = MessageStatus.Sent,
)

enum class MessageStatus {
  Sending,
  Sent,
  Confirmed,
  Failed,
}

/**
 * Format a chat message timestamp for display (`HH:mm` today, `dd/MM HH:mm` otherwise).
 * Platform-specific because date/time formatting is JVM-only here; Android and desktop both back it
 * with `java.time`.
 */
internal expect fun formatChatTimestamp(instant: Instant): String

private const val ChatBubbleMine = 0
private const val ChatBubbleReceived = 1

/** Scrollable message list with auto-scroll to newest message. */
@Composable
fun ChatMessageList(
  messages: List<ChatMessage>,
  modifier: Modifier = Modifier,
  state: LazyListState = rememberLazyListState(),
  onRetry: ((ChatMessage) -> Unit)? = null,
) {
  // reverseLayout anchors the list to the bottom so the keyboard
  // pushes the latest messages up instead of scrolling them off-screen.
  val reversed = messages.asReversed()
  if (messages.isEmpty()) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
      Text(
        text = stringResource(Res.string.chat_empty),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  } else {
    LazyColumn(
      modifier = modifier.fillMaxSize().padding(horizontal = 12.dp),
      state = state,
      reverseLayout = true,
      verticalArrangement = Arrangement.spacedBy(4.dp),
      contentPadding = PaddingValues(vertical = 8.dp),
    ) {
      items(
        reversed,
        key = { it.id },
        // Own and received bubbles lay out differently (sender header vs. delivery status), so
        // only reuse compositions between bubbles of the same side.
        contentType = { if (it.isMine) ChatBubbleMine else ChatBubbleReceived },
      ) { msg ->
        ChatBubble(
          msg,
          modifier = Modifier.animateItem(),
          onRetry =
            if (msg.status == MessageStatus.Failed && onRetry != null) {
              { onRetry(msg) }
            } else null,
        )
      }
    }
  }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChatBubble(message: ChatMessage, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
  val alignment = if (message.isMine) Alignment.CenterEnd else Alignment.CenterStart
  val bubbleColor =
    if (message.isMine) MaterialTheme.colorScheme.primaryContainer
    else MaterialTheme.colorScheme.surfaceContainerHigh
  val textColor =
    if (message.isMine) MaterialTheme.colorScheme.onPrimaryContainer
    else MaterialTheme.colorScheme.onSurface
  val subtleColor = textColor.copy(alpha = 0.75f)
  val shape =
    RoundedCornerShape(
      topStart = 12.dp,
      topEnd = 12.dp,
      bottomStart = if (message.isMine) 12.dp else 4.dp,
      bottomEnd = if (message.isMine) 4.dp else 12.dp,
    )

  Box(
    modifier =
      modifier
        .fillMaxWidth()
        .padding(
          start = if (message.isMine) 48.dp else 0.dp,
          end = if (message.isMine) 0.dp else 48.dp,
        ),
    contentAlignment = alignment,
  ) {
    Surface(shape = shape, color = bubbleColor, modifier = Modifier) {
      Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
        // Sender header: name + SNR on same row
        if (!message.isMine && message.senderName != null) {
          Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
              text = message.senderName,
              style = MaterialTheme.typography.labelMedium,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.primary,
              modifier = Modifier.weight(1f, fill = false),
            )
            message.snr?.let { snr ->
              Spacer(Modifier.size(8.dp))
              Text(
                text = "SNR $snr",
                style = MaterialTheme.typography.labelSmall,
                color = subtleColor,
              )
            }
          }
        }

        // Message text
        SelectionContainer {
          Text(
            text = message.text,
            style = MaterialTheme.typography.bodyMedium,
            color = textColor,
            modifier =
              Modifier.padding(
                top = if (!message.isMine && message.senderName != null) 2.dp else 0.dp,
              ),
          )
        }

        // Footer: timestamp + status
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          modifier = Modifier.padding(top = 3.dp),
        ) {
          Text(
            text = formatChatTimestamp(message.timestamp),
            style = MaterialTheme.typography.labelSmall,
            color = subtleColor,
          )
          if (message.isMine) {
            Text(text = "·", style = MaterialTheme.typography.labelSmall, color = subtleColor)
            val motionScheme = MaterialTheme.motionScheme
            AnimatedContent(
              targetState = message.status,
              transitionSpec = {
                fadeIn(motionScheme.fastEffectsSpec()) togetherWith
                  fadeOut(motionScheme.fastEffectsSpec())
              },
              label = "status",
            ) { status ->
              val statusText =
                when (status) {
                  MessageStatus.Sending -> stringResource(Res.string.chat_status_sending)
                  MessageStatus.Sent -> stringResource(Res.string.chat_status_sent)
                  MessageStatus.Confirmed -> stringResource(Res.string.chat_status_delivered)
                  MessageStatus.Failed ->
                    if (onRetry != null) stringResource(Res.string.chat_status_failed_retry)
                    else stringResource(Res.string.chat_status_failed)
                }
              Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                color =
                  if (status == MessageStatus.Failed) MaterialTheme.colorScheme.error
                  else subtleColor,
                modifier =
                  if (status == MessageStatus.Failed && onRetry != null)
                    Modifier.clickable(role = Role.Button, onClick = onRetry)
                      .minimumInteractiveComponentSize()
                  else Modifier,
              )
            }
          }
          // SNR for own messages (received messages show it in header)
          if (message.isMine && message.snr != null) {
            Text(
              text = "· SNR ${message.snr}",
              style = MaterialTheme.typography.labelSmall,
              color = subtleColor,
            )
          }
        }
      }
    }
  }
}

/** Share of the byte limit a draft may use before the counter appears. */
private const val COUNTER_THRESHOLD = 0.75f

/**
 * Chat input bar with text field and send button. The radio carries at most [maxBytes] UTF-8 bytes
 * per message, so a counter appears as the draft gets close and a longer draft can't be sent (it
 * could only ever fail).
 */
@Composable
fun ChatInput(
  value: String,
  onValueChange: (String) -> Unit,
  onSend: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  placeholder: String = stringResource(Res.string.chat_hint_message),
  maxBytes: Int = MeshCoreConstants.MAX_TEXT_PAYLOAD_BYTES,
) {
  // Senders trim the draft, so count what would actually be sent.
  val usedBytes = remember(value) { value.trim().encodeToByteArray().size }
  val tooLong = usedBytes > maxBytes
  val canSend = enabled && value.isNotBlank() && !tooLong
  var enterPressed by remember { mutableStateOf(false) }
  var enterMaySubmit by remember { mutableStateOf(false) }
  Row(
    modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    OutlinedTextField(
      value = value,
      onValueChange = onValueChange,
      enabled = enabled,
      placeholder = {
        Text(if (enabled) placeholder else stringResource(Res.string.chat_not_connected))
      },
      maxLines = 4,
      isError = tooLong,
      supportingText =
        if (usedBytes >= maxBytes * COUNTER_THRESHOLD) {
          {
            val count = "$usedBytes/$maxBytes"
            Text(
              if (tooLong) stringResource(Res.string.chat_too_long) + " · " + count else count,
            )
          }
        } else null,
      keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
      keyboardActions = KeyboardActions(onSend = { if (canSend) onSend() }),
      modifier =
        Modifier.weight(1f)
          .onFocusChanged {
            if (!it.isFocused) {
              enterPressed = false
              enterMaySubmit = false
            }
          }
          .onPreviewKeyEvent { event ->
            // Consume both halves of a hardware Enter gesture; submit on release so holding
            // Enter cannot send repeated messages. Consume modified Enter too: the field wraps
            // long drafts but messages have no line breaks to type.
            val modified =
              event.isShiftPressed ||
                event.isCtrlPressed ||
                event.isAltPressed ||
                event.isMetaPressed
            if (enterPressed && modified) enterMaySubmit = false
            if (event.key == Key.Enter) {
              if (event.type == KeyEventType.KeyDown && !enterPressed) {
                enterPressed = true
                enterMaySubmit = !modified && canSend
              } else if (event.type == KeyEventType.KeyUp) {
                val submit = enterPressed && enterMaySubmit && !modified && canSend
                enterPressed = false
                enterMaySubmit = false
                if (submit) onSend()
              }
              true
            } else false
          },
      shape = RoundedCornerShape(24.dp),
    )
    Spacer(Modifier.size(8.dp))
    IconButton(onClick = onSend, enabled = canSend) {
      Icon(
        imageVector = MeshIcons.Send,
        contentDescription = stringResource(Res.string.cd_send),
        tint =
          if (canSend) MaterialTheme.colorScheme.primary
          else MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}
