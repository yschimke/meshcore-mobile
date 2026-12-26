package ee.schimke.meshcore.app.ui

import de.infix.testBalloon.framework.core.testSuite
import ee.schimke.meshcore.components.ui.ConversationPreview
import ee.schimke.meshcore.data.entity.ConversationSummary
import ee.schimke.meshcore.data.entity.MessageDirection
import ee.schimke.meshcore.data.entity.MessageEntity
import ee.schimke.meshcore.data.entity.MessageKind
import kotlin.time.Instant
import org.junit.Assert.assertEquals

val ConversationPreviewsTest by testSuite {
  fun summary(message: MessageEntity, unread: Int = 0) =
    ConversationSummary(message, unread, message.timestampEpochMs)

  fun received(
    kind: MessageKind,
    key: String? = null,
    channel: Int? = null,
    sender: String? = null,
  ) =
    MessageEntity(
      deviceId = "ble:aa",
      kind = kind,
      direction = MessageDirection.RECEIVED,
      contactPublicKeyHex = key,
      channelIndex = channel,
      senderName = sender,
      text = "hi",
      timestampEpochMs = 1_000,
    )

  val at = Instant.fromEpochMilliseconds(1_000)
  val conversations =
    listOf(
      summary(received(MessageKind.DM, key = "11"), unread = 2),
      summary(received(MessageKind.DM, key = "22").copy(direction = MessageDirection.SENT)),
      summary(received(MessageKind.CHANNEL, channel = 0, sender = "eve"), unread = 1),
      summary(received(MessageKind.CHANNEL, channel = 1, sender = "me")),
    )

  test("contacts are keyed by public key") {
    assertEquals(
      mapOf(
        "11" to ConversationPreview("hi", at, unreadCount = 2),
        "22" to ConversationPreview("hi", at, isMine = true),
      ),
      conversations.contactPreviews(),
    )
  }

  test("channels are keyed by index, and a message under this radio's name is ours") {
    assertEquals(
      mapOf(
        0 to ConversationPreview("hi", at, senderName = "eve", unreadCount = 1),
        1 to ConversationPreview("hi", at, isMine = true, senderName = "me"),
      ),
      conversations.channelPreviews(selfName = "me"),
    )
  }
}
