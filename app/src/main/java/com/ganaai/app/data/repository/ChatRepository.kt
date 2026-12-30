package com.ganaai.app.data.repository

import com.ganaai.app.ai.AiConversationTurn
import com.ganaai.app.data.db.ChatDao
import com.ganaai.app.data.db.ConversationEntity
import com.ganaai.app.data.db.MessageEntity
import com.ganaai.app.data.firebase.FirestoreSyncRepository
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Single source of truth for local chat conversations and messages.
 * Shared between the dashboard UI and the floating overlay.
 * Mirrors writes to Cloud Firestore asynchronously so offline chat stays instant.
 *
 * Every row is scoped to the account that created it: [setOwnerUid] is called when the
 * Firebase session changes, and all reads are filtered by that uid, so signing out and
 * signing in as someone else on the same phone never exposes the previous account's chats.
 */
class ChatRepository(
    private val chatDao: ChatDao,
    private val firestoreSync: FirestoreSyncRepository? = null,
) {
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ownerUid = MutableStateFlow(ANONYMOUS_OWNER)

    // Cloud writes are fire-and-forget so chat stays instant offline, but they have to be
    // awaitable at sign-out: otherwise a message sent seconds before signing out is wiped
    // from the device before it ever reached Firestore.
    private val pendingSyncJobs = mutableSetOf<Job>()
    private val pendingSyncLock = Any()

    private fun launchSync(block: suspend () -> Unit) {
        val job = syncScope.launch { block() }
        synchronized(pendingSyncLock) { pendingSyncJobs.add(job) }
        job.invokeOnCompletion { synchronized(pendingSyncLock) { pendingSyncJobs.remove(job) } }
    }

    /**
     * Waits for every queued cloud write to finish.
     * Returns true when everything landed, false when the timeout ran out first.
     */
    suspend fun flushPendingSyncs(timeoutMs: Long = DEFAULT_FLUSH_TIMEOUT_MS): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val jobs = synchronized(pendingSyncLock) { pendingSyncJobs.toList() }
            if (jobs.isEmpty()) return true
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0L) return false
            val finished = withTimeoutOrNull(remaining) {
                jobs.joinAll()
                true
            }
            if (finished == null) return false
        }
    }

    /** Points the repository at the signed-in account; null means "signed out, local only". */
    fun setOwnerUid(uid: String?) {
        ownerUid.value = uid?.takeIf { it.isNotBlank() } ?: ANONYMOUS_OWNER
    }

    fun currentOwnerUid(): String = ownerUid.value

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeConversations(): Flow<List<ConversationEntity>> =
        ownerUid.flatMapLatest { uid -> chatDao.observeConversations(uid) }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun searchConversations(query: String): Flow<List<ConversationEntity>> {
        val trimmed = query.trim()
        return ownerUid.flatMapLatest { uid ->
            if (trimmed.isEmpty()) {
                chatDao.observeConversations(uid)
            } else {
                chatDao.searchConversations(uid, trimmed)
            }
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
        val cloudId = UUID.randomUUID().toString()
        val id = chatDao.insertConversation(
            ConversationEntity(
                title = safeTitle,
                createdAt = now,
                updatedAt = now,
                ownerUid = ownerUid.value,
                cloudId = cloudId,
            ),
        )
        firestoreSync?.let { sync ->
            launchSync { sync.syncConversation(cloudId, safeTitle, createdAtMs = now) }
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
        val messageCloudId = UUID.randomUUID().toString()
        val id = chatDao.insertMessage(
            MessageEntity(
                conversationId = conversationId,
                role = role,
                content = content,
                actionSummary = actionSummary,
                createdAt = now,
                cloudId = messageCloudId,
            ),
        )
        chatDao.touchConversation(conversationId, now)
        firestoreSync?.let { sync ->
            launchSync {
                val cloudConversationId = chatDao.getConversationById(conversationId)?.cloudId
                if (!cloudConversationId.isNullOrBlank()) {
                    sync.syncMessage(
                        cloudConversationId = cloudConversationId,
                        messageCloudId = messageCloudId,
                        role = role,
                        content = content,
                    )
                }
            }
        }
        return id
    }

    suspend fun renameConversation(conversationId: Long, title: String) {
        val safeTitle = title.ifBlank { "New conversation" }
        val updatedAt = System.currentTimeMillis()
        chatDao.updateConversationTitle(
            conversationId = conversationId,
            title = safeTitle,
            updatedAt = updatedAt,
        )
        firestoreSync?.let { sync ->
            launchSync {
                val cloudConversationId = chatDao.getConversationById(conversationId)?.cloudId
                if (!cloudConversationId.isNullOrBlank()) {
                    sync.syncConversation(cloudConversationId, safeTitle)
                }
            }
        }
    }

    suspend fun deleteConversation(conversationId: Long) {
        val cloudConversationId = chatDao.getConversationById(conversationId)?.cloudId
        chatDao.deleteConversation(conversationId)
        firestoreSync?.let { sync ->
            if (!cloudConversationId.isNullOrBlank()) {
                launchSync { sync.deleteConversation(cloudConversationId) }
            }
        }
    }

    /**
     * Clears the current account's history everywhere.
     *
     * The cloud delete runs first: deleting only the local rows is what made "clear all"
     * reappear on the next launch, and a half-done wipe is worse than a refused one, so a
     * cloud failure leaves the local rows in place and reports the error.
     */
    suspend fun clearAll(): Result<Unit> {
        val owner = ownerUid.value
        val sync = firestoreSync
        if (sync != null && owner != ANONYMOUS_OWNER) {
            val cloud = sync.clearAllConversations()
            if (cloud.isFailure) {
                return Result.failure(
                    cloud.exceptionOrNull() ?: IllegalStateException("Could not clear cloud history."),
                )
            }
        }
        chatDao.clearConversationsForOwner(owner)
        return Result.success(Unit)
    }

    /**
     * Wipes the local cache without touching the cloud. Used when the account signs out.
     *
     * Any queued cloud write is flushed first, so a message sent moments before signing out
     * still reaches Firestore. If the flush does not finish in time the local rows are still
     * removed — leaving one account's history readable to the next person on the phone is the
     * worse failure — and the caller is told so it can say the last messages may not be saved.
     */
    suspend fun purgeLocalCache(flushTimeoutMs: Long = DEFAULT_FLUSH_TIMEOUT_MS): Boolean {
        val flushed = flushPendingSyncs(flushTimeoutMs)
        chatDao.clearAllConversations()
        return flushed
    }

    /**
     * Pulls conversations and messages owned by the currently signed-in Firebase user
     * into the local Room cache without overwriting newer local entries.
     *
     * Rows are matched on their cloud id (a UUID). Documents written by older builds used a
     * numeric local id as their document id, so those are matched by that id once and then
     * adopted, which keeps existing history instead of duplicating or dropping it.
     */
    suspend fun restoreFromCloud(): Result<Int> {
        val sync = firestoreSync ?: return Result.success(0)
        val owner = ownerUid.value
        if (owner == ANONYMOUS_OWNER) return Result.success(0)
        return sync.fetchConversationsWithMessages().map { cloudConversations ->
            var restored = 0
            for (conv in cloudConversations) {
                val existing = chatDao.getConversationByCloudId(conv.cloudId)
                    ?: conv.legacyId?.let { chatDao.getConversationById(it) }
                val localId: Long
                if (existing == null) {
                    localId = chatDao.insertConversation(
                        ConversationEntity(
                            title = conv.title,
                            createdAt = conv.createdAtMs,
                            updatedAt = conv.updatedAtMs,
                            ownerUid = owner,
                            cloudId = conv.cloudId,
                        ),
                    )
                    restored++
                } else {
                    localId = existing.id
                    if (existing.cloudId != conv.cloudId || existing.ownerUid != owner) {
                        chatDao.adoptCloudConversation(
                            id = existing.id,
                            ownerUid = owner,
                            cloudId = conv.cloudId,
                            title = conv.title,
                            updatedAt = conv.updatedAtMs,
                        )
                    } else if (conv.updatedAtMs > existing.updatedAt) {
                        chatDao.updateConversationTitle(existing.id, conv.title, conv.updatedAtMs)
                    }
                }
                for (msg in conv.messages) {
                    val existingMessage = chatDao.getMessageByCloudId(msg.cloudId)
                        ?: msg.legacyId?.let { chatDao.getMessageById(it) }
                    if (existingMessage == null) {
                        chatDao.insertMessage(
                            MessageEntity(
                                conversationId = localId,
                                role = msg.role,
                                content = msg.content,
                                actionSummary = null,
                                createdAt = msg.timestampMs,
                                cloudId = msg.cloudId,
                            ),
                        )
                    } else if (existingMessage.cloudId != msg.cloudId) {
                        chatDao.adoptCloudMessage(existingMessage.id, msg.cloudId)
                    }
                }
            }
            restored
        }
    }

    companion object {
        /** Bucket for conversations created while signed out. */
        const val ANONYMOUS_OWNER = "local"

        /** How long sign-out waits for queued cloud writes before giving up. */
        const val DEFAULT_FLUSH_TIMEOUT_MS = 8_000L
    }
}
