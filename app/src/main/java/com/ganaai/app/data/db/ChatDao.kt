package com.ganaai.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatDao {
    @Query("SELECT * FROM conversations WHERE ownerUid = :ownerUid ORDER BY updatedAt DESC")
    fun observeConversations(ownerUid: String): Flow<List<ConversationEntity>>

    @Query(
        "SELECT * FROM conversations " +
            "WHERE ownerUid = :ownerUid AND title LIKE '%' || :query || '%' " +
            "ORDER BY updatedAt DESC",
    )
    fun searchConversations(ownerUid: String, query: String): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt ASC")
    fun observeMessages(conversationId: Long): Flow<List<MessageEntity>>

    @Query("SELECT * FROM conversations WHERE id = :conversationId LIMIT 1")
    suspend fun getConversationById(conversationId: Long): ConversationEntity?

    @Query("SELECT * FROM conversations WHERE cloudId = :cloudId LIMIT 1")
    suspend fun getConversationByCloudId(cloudId: String): ConversationEntity?

    @Query("SELECT * FROM messages WHERE id = :messageId LIMIT 1")
    suspend fun getMessageById(messageId: Long): MessageEntity?

    @Query("SELECT * FROM messages WHERE cloudId = :cloudId LIMIT 1")
    suspend fun getMessageByCloudId(cloudId: String): MessageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConversation(conversation: ConversationEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: MessageEntity): Long

    @Query("UPDATE conversations SET title = :title, updatedAt = :updatedAt WHERE id = :conversationId")
    suspend fun updateConversationTitle(conversationId: Long, title: String, updatedAt: Long)

    @Query("UPDATE conversations SET updatedAt = :updatedAt WHERE id = :conversationId")
    suspend fun touchConversation(conversationId: Long, updatedAt: Long)

    /** Takes ownership of a row that came from an older build (no cloudId, no ownerUid). */
    @Query(
        "UPDATE conversations SET ownerUid = :ownerUid, cloudId = :cloudId, title = :title, " +
            "updatedAt = :updatedAt WHERE id = :id",
    )
    suspend fun adoptCloudConversation(
        id: Long,
        ownerUid: String,
        cloudId: String,
        title: String,
        updatedAt: Long,
    )

    @Query("UPDATE messages SET cloudId = :cloudId WHERE id = :id")
    suspend fun adoptCloudMessage(id: Long, cloudId: String)

    @Query("DELETE FROM conversations WHERE id = :conversationId")
    suspend fun deleteConversation(conversationId: Long)

    @Query("DELETE FROM conversations WHERE ownerUid = :ownerUid")
    suspend fun clearConversationsForOwner(ownerUid: String)

    @Query("DELETE FROM conversations")
    suspend fun clearAllConversations()
}
