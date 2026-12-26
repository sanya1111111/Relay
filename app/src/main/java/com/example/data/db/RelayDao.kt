package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface RelayDao {
    @Query("SELECT * FROM chat_threads ORDER BY lastMessageTime DESC")
    fun observeAllChats(): Flow<List<ChatThreadEntity>>

    @Query("SELECT * FROM chat_threads WHERE chatId = :chatId LIMIT 1")
    fun observeChat(chatId: String): Flow<ChatThreadEntity?>

    @Query("SELECT * FROM chat_threads WHERE chatId = :chatId LIMIT 1")
    suspend fun getChatById(chatId: String): ChatThreadEntity?

    @Query("SELECT * FROM chat_threads WHERE peerId = :peerId LIMIT 1")
    suspend fun getChatByPeerId(peerId: String): ChatThreadEntity?

    @Query("SELECT * FROM chat_threads WHERE deviceAddress = :deviceAddress AND deviceAddress != '' LIMIT 1")
    suspend fun getChatByDeviceAddress(deviceAddress: String): ChatThreadEntity?

    @Query("UPDATE messages SET chatId = :newChatId WHERE chatId = :oldChatId")
    suspend fun moveMessagesToChat(oldChatId: String, newChatId: String)

    @Query("SELECT * FROM chat_threads")
    suspend fun getAllChatsSnapshot(): List<ChatThreadEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChat(chat: ChatThreadEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChats(chats: List<ChatThreadEntity>)

    @Query("UPDATE chat_threads SET themeId = :themeId WHERE chatId = :chatId")
    suspend fun updateChatTheme(chatId: String, themeId: String)

    @Query(
        "UPDATE chat_threads SET lockEnabled = :enabled, pinSaltHex = :salt, pinHashHex = :hash, biometricEnabled = :biometric WHERE chatId = :chatId"
    )
    suspend fun updateChatLock(
        chatId: String,
        enabled: Boolean,
        salt: String,
        hash: String,
        biometric: Boolean,
    )

    @Query("UPDATE chat_threads SET lastMessagePreview = :preview, lastMessageTime = :timestamp, unreadCount = :unread WHERE chatId = :chatId")
    suspend fun updateChatPreview(chatId: String, preview: String, timestamp: Long, unread: Int)

    @Query("UPDATE chat_threads SET unreadCount = 0 WHERE chatId = :chatId")
    suspend fun clearUnread(chatId: String)

    @Query("DELETE FROM chat_threads WHERE chatId = :chatId")
    suspend fun deleteChat(chatId: String)

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY timestampMillis ASC")
    fun observeMessages(chatId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages ORDER BY timestampMillis ASC")
    suspend fun getAllMessagesSnapshot(): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(message: MessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(messages: List<MessageEntity>)

    @Query("SELECT * FROM messages WHERE messageId = :messageId LIMIT 1")
    suspend fun getMessageById(messageId: String): MessageEntity?

    @Query("SELECT * FROM messages WHERE chatId = :chatId AND isOutgoing = 1 AND (deliveryState = 'QUEUED' OR deliveryState = 'SENDING') ORDER BY timestampMillis ASC")
    suspend fun getPendingOutgoingMessages(chatId: String): List<MessageEntity>

    @Query("UPDATE messages SET deliveryState = :state WHERE messageId = :messageId")
    suspend fun updateMessageState(messageId: String, state: String)

    @Query("UPDATE messages SET deliveryState = 'SENT' WHERE messageId = :messageId AND deliveryState IN ('QUEUED', 'SENDING')")
    suspend fun markMessageSentIfPending(messageId: String)

    @Query("UPDATE messages SET deliveryState = 'DELIVERED' WHERE messageId = :messageId AND deliveryState IN ('QUEUED', 'SENDING', 'SENT', 'RELAYED')")
    suspend fun markMessageDeliveredIfNotSeen(messageId: String)

    @Query("UPDATE messages SET deliveryState = 'SEEN' WHERE messageId = :messageId AND isOutgoing = 1")
    suspend fun markMessageSeen(messageId: String)

    @Query("UPDATE messages SET deliveryState = 'SEEN' WHERE chatId = :chatId AND isOutgoing = 1 AND timestampMillis <= :upToTimestamp AND deliveryState IN ('QUEUED', 'SENDING', 'SENT', 'RELAYED', 'DELIVERED')")
    suspend fun markMessagesSeenUpTo(chatId: String, upToTimestamp: Long)

    @Query("SELECT MAX(timestampMillis) FROM messages WHERE chatId = :chatId AND isOutgoing = 0")
    suspend fun getMaxIncomingTimestamp(chatId: String): Long?

    @Query("UPDATE messages SET mediaUri = :mediaUri, mediaSizeBytes = :sizeBytes, deliveryState = :state WHERE messageId = :messageId")
    suspend fun updateMessageMediaCompleted(messageId: String, mediaUri: String, sizeBytes: Long, state: String)

    @Query("DELETE FROM messages WHERE chatId = :chatId")
    suspend fun deleteMessagesForChat(chatId: String)

    @Query("DELETE FROM messages WHERE messageId = :messageId")
    suspend fun deleteMessage(messageId: String)

    @Query("SELECT * FROM peers ORDER BY isConnected DESC, lastSeenMillis DESC")
    fun observePeers(): Flow<List<PeerEntity>>

    @Query("SELECT * FROM peers")
    suspend fun getAllPeersSnapshot(): List<PeerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPeer(peer: PeerEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPeers(peers: List<PeerEntity>)

    @Query("DELETE FROM peers")
    suspend fun clearPeers()
}
