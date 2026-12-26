package ee.schimke.meshcore.components.ui

import ee.schimke.meshcore.core.model.ReceivedChannelMessage
import ee.schimke.meshcore.core.model.ReceivedDirectMessage
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** String storage such as a browser's localStorage. */
interface ChatStorage {
  fun get(key: String): String?

  /** False when there is no room, or storage is turned off. */
  fun set(key: String, value: String): Boolean

  fun remove(key: String)

  fun keys(): List<String>
}

/**
 * Conversation history for hosts without a database, one JSON value per conversation. A radio hands
 * over each message once, so without this a page reload loses it for good. [radioKey] is the
 * radio's public key: every radio has its own history. Keeps the newest [maxMessages] of each
 * conversation. Not thread safe: a browser has one thread.
 */
class StoredChatHistory(
  private val storage: ChatStorage,
  private val radioKey: String,
  private val selfName: String,
  private val maxMessages: Int = 500,
) : ChatHistoryStore {
  private val conversations = mutableMapOf<String, Conversation>()
  private val sending = mutableMapOf<Long, Conversation>()
  private var lastId = 0L

  override fun messages(destination: ChatDestination): Flow<List<ChatMessage>> =
    conversation(destination.storageName()).messages.map { stored ->
      stored.map { it.toChatMessage(destination) }
    }

  override suspend fun receive(message: ReceivedDirectMessage) =
    conversation(directName(message.senderPrefix.toHex()))
      .receive(
        StoredMessage(
          id = nextId(),
          text = message.text,
          timestampMs = message.timestamp.toEpochMilliseconds(),
          snr = message.snr,
        ),
      )

  override suspend fun receive(message: ReceivedChannelMessage) =
    conversation(channelName(message.channelIndex))
      .receive(
        StoredMessage(
          id = nextId(),
          text = message.text,
          timestampMs = message.timestamp.toEpochMilliseconds(),
          sender = message.sender,
          snr = message.snr,
        ),
      )

  override suspend fun sending(destination: ChatDestination, message: ChatMessage): Long {
    val conversation = conversation(destination.storageName())
    val id = nextId()
    sending[id] = conversation
    conversation.add(
      StoredMessage(
        id = id,
        text = message.text,
        timestampMs = message.timestamp.toEpochMilliseconds(),
        sender = selfName,
        isMine = true,
        status = MessageStatus.Sending,
      ),
    )
    return id
  }

  override suspend fun updateStatus(id: Long, status: MessageStatus) {
    val conversation = sending[id] ?: return
    if (status != MessageStatus.Sending) sending.remove(id)
    conversation.setStatus(id, status)
  }

  // Seeded from the clock so ids stay unique across visits.
  private fun nextId(): Long {
    lastId = maxOf(lastId + 1, Clock.System.now().toEpochMilliseconds())
    return lastId
  }

  private fun conversation(name: String) =
    conversations.getOrPut(name) { Conversation(keyPrefix(radioKey) + name) }

  private inner class Conversation(private val key: String) {
    val messages = MutableStateFlow(load())
    // Every received message this session, including any since trimmed: the client reports its
    // whole
    // list each time one arrives.
    private val received =
      messages.value.filterNot { it.isMine }.mapTo(mutableSetOf()) { it.identity }

    fun receive(message: StoredMessage) {
      if (received.add(message.identity)) add(message)
    }

    fun add(message: StoredMessage) {
      messages.update { (it + message).takeLast(maxMessages) }
      save()
    }

    fun setStatus(id: Long, status: MessageStatus) {
      messages.update { all -> all.map { if (it.id == id) it.copy(status = status) else it } }
      save()
    }

    private fun load(): List<StoredMessage> =
      storage
        .get(key)
        ?.let { runCatching { json.decodeFromString<List<StoredMessage>>(it) }.getOrNull() }
        .orEmpty()
        // The page went away before the radio answered.
        .map {
          if (it.status == MessageStatus.Sending) it.copy(status = MessageStatus.Failed) else it
        }

    // When storage is full, the newest messages are worth more than the oldest. All of them stay on
    // screen until the radio is disconnected.
    private fun save() {
      if (storage.set(key, json.encodeToString(messages.value))) return
      storage.set(key, json.encodeToString(messages.value.takeLast(maxMessages / 10)))
    }
  }

  companion object {
    private val json = Json { ignoreUnknownKeys = true }

    private fun keyPrefix(radioKey: String) = "meshcore-chat-v1.$radioKey."

    /** Deletes everything stored for a radio. */
    fun delete(storage: ChatStorage, radioKey: String) {
      storage.keys().filter { it.startsWith(keyPrefix(radioKey)) }.forEach(storage::remove)
    }

    // Received messages carry only the first 6 bytes (12 hex digits) of the sender's key.
    private fun directName(contactKey: String) = "contact-${contactKey.take(12)}"

    private fun channelName(index: Int) = "channel-$index"

    private fun ChatDestination.storageName() =
      when (this) {
        is ChatDestination.Contact -> directName(key)
        is ChatDestination.Channel -> channelName(index)
      }
  }
}

@Serializable
private data class StoredMessage(
  val id: Long,
  val text: String,
  val timestampMs: Long,
  val sender: String? = null,
  val snr: Int? = null,
  val isMine: Boolean = false,
  val status: MessageStatus = MessageStatus.Sent,
) {
  val identity
    get() = Triple(timestampMs, sender, text)

  fun toChatMessage(destination: ChatDestination) =
    ChatMessage(
      id = "stored-$id",
      senderName =
        if (destination is ChatDestination.Contact && !isMine) destination.name else sender,
      text = text,
      timestamp = Instant.fromEpochMilliseconds(timestampMs),
      snr = snr,
      isMine = isMine,
      status = status,
    )
}
