package ee.schimke.meshcore.app.ui

import ee.schimke.meshcore.components.ui.ConversationPreview
import ee.schimke.meshcore.data.entity.ConversationSummary
import ee.schimke.meshcore.data.entity.MessageDirection
import ee.schimke.meshcore.data.entity.MessageKind
import kotlin.time.Instant

/** Row previews for the contacts, by public key in hex. */
internal fun List<ConversationSummary>.contactPreviews(): Map<String, ConversationPreview> =
  filter {
    it.lastMessage.kind == MessageKind.DM
  }
  .mapNotNull { summary ->
    summary.lastMessage.contactPublicKeyHex?.let { it to summary.toPreview(selfName = null) }
  }
  .toMap()

/** Row previews for the channels, by index. [selfName] picks out the messages this device sent. */
internal fun List<ConversationSummary>.channelPreviews(
  selfName: String?,
): Map<Int, ConversationPreview> = filter {
  it.lastMessage.kind == MessageKind.CHANNEL
}
  .mapNotNull { summary ->
    summary.lastMessage.channelIndex?.let { it to summary.toPreview(selfName) }
  }
  .toMap()

private fun ConversationSummary.toPreview(selfName: String?): ConversationPreview =
  ConversationPreview(
    text = lastMessage.text,
    timestamp = Instant.fromEpochMilliseconds(lastMessage.timestampEpochMs),
    isMine =
      lastMessage.direction == MessageDirection.SENT ||
        (selfName != null && lastMessage.senderName == selfName),
    senderName = lastMessage.senderName,
    unreadCount = unreadCount,
  )
