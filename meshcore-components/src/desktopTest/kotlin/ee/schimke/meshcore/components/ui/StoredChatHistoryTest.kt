package ee.schimke.meshcore.components.ui

import de.infix.testBalloon.framework.core.testSuite
import ee.schimke.meshcore.core.model.PublicKey
import ee.schimke.meshcore.core.model.ReceivedChannelMessage
import ee.schimke.meshcore.core.model.ReceivedDirectMessage
import ee.schimke.meshcore.core.protocol.TextType
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.io.bytestring.ByteString

private const val ALICE = "11aa22bb33cc"
private val alice = ChatDestination.Contact(ALICE.padEnd(64, '0'), "Alice")
private val public = ChatDestination.Channel(0, "Public")
private val time = Instant.fromEpochSeconds(1_798_000_000)

private fun direct(text: String, at: Instant = time) =
  ReceivedDirectMessage(
    20,
    PublicKey.ofPrefix(ByteString(ALICE.hexToByteArray())),
    0,
    at,
    TextType.Plain,
    text,
  )

private fun mine(text: String) =
  ChatMessage("x", null, text, time, isMine = true, status = MessageStatus.Sending)

private class FakeStorage(var room: Int = Int.MAX_VALUE) : ChatStorage {
  val values = mutableMapOf<String, String>()

  override fun get(key: String) = values[key]

  override fun set(key: String, value: String) =
    (value.length <= room).also { if (it) values[key] = value }

  override fun remove(key: String) {
    values.remove(key)
  }

  override fun keys() = values.keys.toList()
}

private suspend fun ChatHistoryStore.texts(destination: ChatDestination) =
  messages(destination).first().map { it.text }

val StoredChatHistoryTest by testSuite {
  test("messages survive a reload, once each") {
    val storage = FakeStorage()
    val first = StoredChatHistory(storage, "radio", "Me")
    // The client reports its whole list again with each new message.
    first.receive(direct("one"))
    first.receive(direct("one"))
    first.receive(direct("two"))
    first.receive(ReceivedChannelMessage(20, 0, 0, time, TextType.Plain, "Bob: hello"))

    val reloaded = StoredChatHistory(storage, "radio", "Me")
    reloaded.receive(direct("one"))
    assertEquals(listOf("one", "two"), reloaded.texts(alice))
    assertEquals("Alice", reloaded.messages(alice).first().first().senderName)
    assertEquals(1, reloaded.texts(public).size)
  }

  test("a send interrupted by a reload is shown as failed") {
    val storage = FakeStorage()
    val first = StoredChatHistory(storage, "radio", "Me")
    first.updateStatus(first.sending(alice, mine("arrived")), MessageStatus.Sent)
    first.sending(alice, mine("lost"))

    val statuses =
      StoredChatHistory(storage, "radio", "Me").messages(alice).first().map { it.status }
    assertEquals(listOf(MessageStatus.Sent, MessageStatus.Failed), statuses)
  }

  test("radios don't share history, and forgetting one keeps the other") {
    val storage = FakeStorage()
    StoredChatHistory(storage, "radio", "Me").receive(direct("one"))
    StoredChatHistory(storage, "other", "Me").receive(direct("two"))

    StoredChatHistory.delete(storage, "radio")
    assertEquals(emptyList(), StoredChatHistory(storage, "radio", "Me").texts(alice))
    assertEquals(listOf("two"), StoredChatHistory(storage, "other", "Me").texts(alice))
  }

  test("only the newest messages are kept") {
    val storage = FakeStorage()
    val history = StoredChatHistory(storage, "radio", "Me", maxMessages = 3)
    repeat(5) { history.receive(direct("m$it")) }
    // Trimmed messages the client reports again don't come back.
    history.receive(direct("m0"))
    assertEquals(listOf("m2", "m3", "m4"), history.texts(alice))
  }

  test("full storage keeps the newest messages, and all of them on screen") {
    val storage = FakeStorage(room = 500)
    val history = StoredChatHistory(storage, "radio", "Me", maxMessages = 20)
    repeat(20) { history.receive(direct("message $it")) }
    assertEquals(20, history.texts(alice).size)
    val reloaded = StoredChatHistory(storage, "radio", "Me").texts(alice)
    assertTrue(reloaded.isNotEmpty() && reloaded.last() == "message 19", "$reloaded")
  }

  test("unreadable data starts an empty conversation") {
    val storage = FakeStorage()
    StoredChatHistory(storage, "radio", "Me").receive(direct("one"))
    storage.values.keys.toList().forEach { storage.values[it] = "not json" }
    assertEquals(emptyList(), StoredChatHistory(storage, "radio", "Me").texts(alice))
  }
}
