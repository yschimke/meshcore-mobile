package ee.schimke.meshcore.components.ui

import de.infix.testBalloon.framework.core.testSuite
import kotlin.test.assertEquals
import kotlin.time.Instant

val ChatHistoryTest by testSuite {
  test("echoed channel send renders once") {
    val merged = mergeChatHistory(listOf(echo()), listOf(local), "me", dedupeEchoes = true)
    assertEquals(listOf(local), merged)
  }

  test("echo matches without known self name") {
    val merged = mergeChatHistory(listOf(echo()), listOf(local), null, dedupeEchoes = true)
    assertEquals(listOf(local), merged)
  }

  test("same text from another sender is kept") {
    val other = echo(sender = "bob")
    val merged = mergeChatHistory(listOf(other), listOf(local), "me", dedupeEchoes = true)
    assertEquals(listOf(other, local), merged)
  }

  test("different second or text is kept") {
    val later = echo(at = Instant.fromEpochSeconds(sentAt.epochSeconds + 1))
    val otherText = echo(text = "bye")
    val merged =
      mergeChatHistory(listOf(later, otherText), listOf(local), "me", dedupeEchoes = true)
    assertEquals(3, merged.size)
  }

  test("each send absorbs at most one echo") {
    val merged = mergeChatHistory(listOf(echo(), echo()), listOf(local), "me", dedupeEchoes = true)
    assertEquals(2, merged.size)
  }

  test("direct messages are not deduplicated") {
    val merged = mergeChatHistory(listOf(echo()), listOf(local), "me", dedupeEchoes = false)
    assertEquals(2, merged.size)
  }

  test("persisted echo uses the name when the message was sent") {
    val saved = local.copy(senderName = "old radio name")
    val merged =
      mergeChatHistory(
        listOf(echo(sender = "old radio name")),
        listOf(saved),
        "new radio name",
        dedupeEchoes = true,
      )
    assertEquals(listOf(saved), merged)
  }

  test("current name does not absorb another historical senders message") {
    val saved = local.copy(senderName = "old radio name")
    val other = echo(sender = "new radio name")
    val merged =
      mergeChatHistory(listOf(other), listOf(saved), "new radio name", dedupeEchoes = true)
    assertEquals(listOf(other, saved), merged)
  }
}

private val sentAt = Instant.fromEpochMilliseconds(1_700_000_000_250)

private val local =
  ChatMessage("sent-1", null, "hello", sentAt, isMine = true, status = MessageStatus.Sent)

private fun echo(
  text: String = "hello",
  sender: String? = "me",
  at: Instant = Instant.fromEpochSeconds(sentAt.epochSeconds),
) = ChatMessage("channel-0-$at", sender, text, at, snr = 4, isMine = false)
