package ee.schimke.meshcore.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import ee.schimke.meshcore.data.entity.ConversationSummary
import ee.schimke.meshcore.data.entity.MessageEntity
import ee.schimke.meshcore.data.entity.MessageKind
import ee.schimke.meshcore.data.entity.MessageStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {
  @Query(
    """
        SELECT * FROM message
        WHERE deviceId = :deviceId AND kind = 'DM' AND contactPublicKeyHex = :contactKeyHex
        ORDER BY timestampEpochMs ASC
    """,
  )
  fun observeDms(deviceId: String, contactKeyHex: String): Flow<List<MessageEntity>>

  // Received DMs carry a public-key prefix when the contact is not yet known.
  @Query(
    """
    SELECT * FROM message WHERE deviceId = :deviceId AND kind = 'DM'
      AND (contactPublicKeyHex = :contactKeyHex OR
        (direction = 'RECEIVED' AND :contactKeyHex LIKE contactPublicKeyHex || '%'))
    ORDER BY timestampEpochMs ASC, rowId ASC
  """,
  )
  fun observeDesktopDms(deviceId: String, contactKeyHex: String): Flow<List<MessageEntity>>

  @Query(
    """
    SELECT COUNT(*) FROM message WHERE deviceId = :deviceId AND direction = 'RECEIVED'
      AND kind = :kind AND contactPublicKeyHex IS :contactKeyHex
      AND channelIndex IS :channelIndex AND senderName IS :senderName
      AND timestampEpochMs = :timestampMs AND text = :text
  """,
  )
  suspend fun countReceivedDuplicates(
    deviceId: String,
    kind: MessageKind,
    contactKeyHex: String?,
    channelIndex: Int?,
    senderName: String?,
    timestampMs: Long,
    text: String,
  ): Int

  @Query(
    """
    UPDATE message SET status = 'FAILED'
    WHERE deviceId = :deviceId AND direction = 'SENT' AND status = 'SENDING'
  """,
  )
  suspend fun failInterruptedSends(deviceId: String)

  @Query("UPDATE message SET status = 'FAILED' WHERE direction = 'SENT' AND status = 'SENDING'")
  suspend fun failAllInterruptedSends()

  @Query(
    """
        SELECT * FROM message
        WHERE deviceId = :deviceId AND kind = 'CHANNEL' AND channelIndex = :channelIndex
        ORDER BY timestampEpochMs ASC
    """,
  )
  fun observeChannelMessages(deviceId: String, channelIndex: Int): Flow<List<MessageEntity>>

  @Insert suspend fun insert(message: MessageEntity): Long

  @Query("UPDATE message SET status = :status WHERE ackHash = :ackHash AND direction = 'SENT'")
  suspend fun updateStatusByAckHash(ackHash: Int, status: MessageStatus)

  @Query("UPDATE message SET status = :status, ackHash = :ackHash WHERE rowId = :rowId")
  suspend fun updateStatusAndAckByRowId(rowId: Long, status: MessageStatus, ackHash: Int?)

  @Query("UPDATE message SET status = :status WHERE rowId = :rowId")
  suspend fun updateStatusByRowId(rowId: Long, status: MessageStatus)

  @Query(
    """
        SELECT * FROM message
        WHERE deviceId = :deviceId
        ORDER BY timestampEpochMs DESC
        LIMIT :limit
    """,
  )
  suspend fun getRecentMessages(deviceId: String, limit: Int): List<MessageEntity>

  // With a lone MAX(), SQLite takes the other columns from the row holding the maximum.
  @Query(
    """
        SELECT *, MAX(timestampEpochMs) AS lastTimestampEpochMs, SUM(isRead = 0) AS unreadCount
        FROM message
        WHERE deviceId = :deviceId
        GROUP BY kind, contactPublicKeyHex, channelIndex
        ORDER BY lastTimestampEpochMs DESC
    """,
  )
  fun observeConversations(deviceId: String): Flow<List<ConversationSummary>>

  @Query(
    """
        UPDATE message SET isRead = 1
        WHERE deviceId = :deviceId AND kind = 'DM' AND contactPublicKeyHex = :contactKeyHex
          AND isRead = 0
    """,
  )
  suspend fun markDmsRead(deviceId: String, contactKeyHex: String)

  @Query(
    """
        UPDATE message SET isRead = 1
        WHERE deviceId = :deviceId AND kind = 'CHANNEL' AND channelIndex = :channelIndex
          AND isRead = 0
    """,
  )
  suspend fun markChannelRead(deviceId: String, channelIndex: Int)

  @Query(
    """
        SELECT DISTINCT contactPublicKeyHex FROM message
        WHERE deviceId = :deviceId AND kind = 'DM' AND contactPublicKeyHex IS NOT NULL
    """,
  )
  fun observeContactedKeys(deviceId: String): Flow<List<String>>

  @Query(
    """
        SELECT DISTINCT channelIndex FROM message
        WHERE deviceId = :deviceId AND kind = 'CHANNEL' AND channelIndex IS NOT NULL
    """,
  )
  fun observeContactedChannelIndices(deviceId: String): Flow<List<Int>>

  @Query(
    """
        SELECT COUNT(*) FROM message
        WHERE deviceId = :deviceId AND kind = :kind
          AND timestampEpochMs = :timestampMs AND text = :text
    """,
  )
  suspend fun countDuplicates(
    deviceId: String,
    kind: MessageKind,
    timestampMs: Long,
    text: String,
  ): Int
}
