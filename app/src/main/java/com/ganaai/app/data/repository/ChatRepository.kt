package com.ganaai.app.data.repository

import com.ganaai.app.ai.AiConversationTurn
import com.ganaai.app.data.db.ChatDao
import com.ganaai.app.data.db.ConversationEntity
import com.ganaai.app.data.db.MessageEntity
import com.ganaai.app.data.firebase.FirestoreSyncRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Single source of truth for local chat conversations and messages.
 * Shared between the dashboard UI and the floating overlay.
 * Mirrors writes to Cloud Firestore asynchronously so offline chat stays instant.
 */
class ChatRepository(
    private val chatDao: ChatDao,
    private val firestoreSync: FirestoreSyncRepository? = null,
) {
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun observeConversations(): Flow<List<ConversationEntity>> = chatDao.observeConversations()

    fun searchConversations(query: String): Flow<List<ConversationEntity>> {
        val trimmed = query.trim()
        return if (trimmed.isEmpty()) {
            chatDao.observeConversations()
        } else {
            chatDao.searchConversations(trimmed)
        }
    }

    fun observeMessages(conversationId: Long): Flow<List<MessageEntity>> =
        chatDao.observeMessages(conversationId)

    suspend fun getRecentTurns(
        conversationId: Long,
        limit: Int = 8,
    ): List<AiConversationTurn> {
        return try {
            chatDao.observeMessages(conversationId)
                .first()
                .takeLast(limit)
                .map { AiConversationTurn(role = it.role, content = it.content) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun createConversation(title: String = "New conversation"): Long {
        val now = System.currentTimeMillis()
        val safeTitle = title.ifBlank { "New conversation" }
        val id = chatDao.insertConversation(
            ConversationEntity(
                title = safeTitle,
                createdAt = now,
                updatedAt = now,
            ),
        )
        firestoreSync?.let { sync ->
            syncScope.launch { sync.syncConversation(id, safeTitle, createdAtMs = now) }
        }
        return id
    }

    suspend fun addMessage(
        conversationId: Long,
        role: String,
        content: String,
        actionSummary: String? = null,
    ): Long {
        val now = System.currentTimeMillis()
        val id = chatDao.insertMessage(
            MessageEntity(
                conversationId = conversationId,
                role = role,
                content = content,
                actionSummary = actionSummary,
                createdAt = now,
            ),
        )
        chatDao.touchConversation(conversationId, now)
        firestoreSync?.let { sync ->
            syncScope.launch {
                sync.syncMessage(
                    localConversationId = conversationId,
                    localMessageId = id,
                    role = role,
                    content = content,
                )
            }
        }
        return id
    }

    suspend fun renameConversation(conversationId: Long, title: String) {
        val safeTitle = title.ifBlank { "New conversation" }
        chatDao.updateConversationTitle(
            conversationId = conversationId,
            title = safeTitle,
            updatedAt = System.currentTimeMillis(),
        )
        firestoreSync?.let { sync ->
            syncScope.launch { sync.syncConversation(conversationId, safeTitle) }
        }
    }

    suspend fun deleteConversation(conversationId: Long) {
        chatDao.deleteConversation(conversationId)
        firestoreSync?.let { sync ->
            syncScope.launch { sync.deleteConversation(conversationId) }
        }
    }

    suspend fun clearAll() {
        chatDao.clearAllConversations()
    }

    /**
     * Pulls conversations and messages owned by the currently signed-in Firebase user
     * into the local Room cache without overwriting newer local entries.
     */
    suspend fun restoreFromCloud(): Result<Int> {
        val sync = firestoreSync ?: return Result.success(0)
        return sync.fetchConversationsWithMessages().map { cloudConversations ->
            var restored = 0
            for (conv in cloudConversations) {
                val existing = chatDao.getConversationById(conv.id)
                if (existing == null || conv.updatedAtMs > existing.updatedAt) {
                    chatDao.insertConversation(
                        ConversationEntity(
                            id = conv.id,
                            title = conv.title,
                            createdAt = existing?.createdAt ?: conv.createdAtMs,
                            updatedAt = conv.updatedAtMs,
                        ),
                    )
                    restored++
                }
                for (msg in conv.messages) {
                    if (chatDao.getMessageById(msg.id) == null) {
                        chatDao.insertMessage(
                            MessageEntity(
                                id = msg.id,
                                conversationId = conv.id,
                                role = msg.role,
                                content = msg.content,
                                actionSummary = null,
                                createdAt = msg.timestampMs,
                            ),
                        )
                    }
                }
            }
            restored
        }
    }
}
