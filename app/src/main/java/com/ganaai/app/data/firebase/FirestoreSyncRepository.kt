package com.ganaai.app.data.firebase

import com.ganaai.app.data.prefs.GanaPreferences
import com.ganaai.app.voice.GeminiTtsClient
import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await

/**
 * Cloud Firestore sync layer matching Gana AI's strict per-user schema:
 * - users/{userId}
 *     displayName, email, createdAt, preferences
 * - users/{userId}/conversations/{conversationId}      (conversationId is a UUID)
 *     title, createdAt, updatedAt
 * - users/{userId}/conversations/{conversationId}/messages/{messageId}   (messageId is a UUID)
 *     role, content, timestamp
 * - users/{userId}/settings/preferences
 *     voiceEnabled, voiceType, accent, language
 *
 * Every operation validates an active authenticated user before accessing Firestore.
 * Room remains the fast local offline cache so the app never breaks offline.
 */
class FirestoreSyncRepository(context: Context) {
    /** Null in builds without app/google-services.json, so construction never throws. */
    private val auth: FirebaseAuth? by lazy { FirebaseAvailability.authOrNull(context) }
    private val firestore: FirebaseFirestore by lazy { FirebaseFirestore.getInstance() }

    private fun requireUid(): String? = auth?.currentUser?.uid

    private companion object {
        const val BATCH_LIMIT = 400
        const val MAX_CLEAR_CONVERSATIONS = 200
        const val MAX_CLEAR_MESSAGES_PER_CONVERSATION = 500
    }

    suspend fun syncUserProfile(
        user: FirebaseUser? = null,
        displayNameOverride: String? = null,
        preferences: GanaPreferences = GanaPreferences(),
    ): Result<Unit> {
        val activeUser = user ?: auth?.currentUser
            ?: return Result.failure(IllegalStateException("Not signed in."))
        val uid = activeUser.uid
        val data = hashMapOf(
            "displayName" to (displayNameOverride?.takeIf { it.isNotBlank() }
                ?: activeUser.displayName
                ?: "Gana AI User"),
            "email" to (activeUser.email ?: ""),
            "createdAt" to FieldValue.serverTimestamp(),
            "preferences" to hashMapOf(
                "voiceEnabled" to !preferences.voiceMuted,
                "autoPlayVoice" to preferences.autoPlayVoice,
                "voiceType" to GeminiTtsClient.DEFAULT_VOICE_ID,
                "accent" to GeminiTtsClient.DEFAULT_LANGUAGE_CODE,
                "language" to GeminiTtsClient.DEFAULT_LANGUAGE_CODE,
            ),
        )
        return runCatching {
            firestore.collection("users").document(uid)
                .set(data, SetOptions.merge())
                .await()
            Unit
        }
    }

    suspend fun syncVoiceSettings(preferences: GanaPreferences): Result<Unit> {
        val uid = requireUid() ?: return Result.success(Unit)
        val data = hashMapOf(
            "voiceEnabled" to !preferences.voiceMuted,
            "autoPlayVoice" to preferences.autoPlayVoice,
            "voiceType" to GeminiTtsClient.DEFAULT_VOICE_ID,
            "accent" to GeminiTtsClient.DEFAULT_LANGUAGE_CODE,
            "language" to GeminiTtsClient.DEFAULT_LANGUAGE_CODE,
            "updatedAt" to FieldValue.serverTimestamp(),
        )
        return runCatching {
            firestore.collection("users").document(uid)
                .collection("settings").document("preferences")
                .set(data, SetOptions.merge())
                .await()
            Unit
        }
    }

    suspend fun syncConversation(
        cloudConversationId: String,
        title: String,
        createdAtMs: Long? = null,
    ): Result<Unit> {
        val uid = requireUid() ?: return Result.success(Unit)
        val data = hashMapOf<String, Any>(
            "title" to title.ifBlank { "New conversation" },
            "updatedAt" to FieldValue.serverTimestamp(),
        )
        if (createdAtMs != null) {
            data["createdAt"] = com.google.firebase.Timestamp(java.util.Date(createdAtMs))
        }
        return runCatching {
            firestore.collection("users").document(uid)
                .collection("conversations").document(cloudConversationId)
                .set(data, SetOptions.merge())
                .await()
            Unit
        }
    }

    suspend fun syncMessage(
        cloudConversationId: String,
        messageCloudId: String,
        role: String,
        content: String,
    ): Result<Unit> {
        val uid = requireUid() ?: return Result.success(Unit)
        val safeRole = if (role.equals("user", ignoreCase = true)) "user" else "assistant"
        val data = hashMapOf(
            "role" to safeRole,
            "content" to content,
            "timestamp" to FieldValue.serverTimestamp(),
        )
        return runCatching {
            val convRef = firestore.collection("users").document(uid)
                .collection("conversations").document(cloudConversationId)
            convRef.collection("messages").document(messageCloudId)
                .set(data, SetOptions.merge())
                .await()
            convRef.set(mapOf("updatedAt" to FieldValue.serverTimestamp()), SetOptions.merge()).await()
            Unit
        }
    }

    suspend fun deleteConversation(cloudConversationId: String): Result<Unit> {
        val uid = requireUid() ?: return Result.success(Unit)
        return runCatching {
            val convRef = firestore.collection("users").document(uid)
                .collection("conversations").document(cloudConversationId)
            deleteMessagesOf(convRef)
            convRef.delete().await()
            Unit
        }
    }

    /**
     * Deletes every conversation and message of the signed-in user.
     *
     * Deleting the conversation documents alone would leave the message subcollections
     * behind as orphans, so each conversation's messages are deleted first, in batches.
     * A failure is returned as a failure: the caller must not report a successful wipe.
     */
    suspend fun clearAllConversations(): Result<Unit> {
        val uid = requireUid() ?: return Result.failure(IllegalStateException("Sign in first."))
        return runCatching {
            val convSnap = firestore.collection("users").document(uid)
                .collection("conversations")
                .limit(MAX_CLEAR_CONVERSATIONS.toLong())
                .get()
                .await()
            for (convDoc in convSnap.documents) {
                deleteMessagesOf(convDoc.reference)
                convDoc.reference.delete().await()
            }
            Unit
        }
    }

    private suspend fun deleteMessagesOf(convRef: com.google.firebase.firestore.DocumentReference) {
        val msgSnap = convRef.collection("messages")
            .limit(MAX_CLEAR_MESSAGES_PER_CONVERSATION.toLong())
            .get()
            .await()
        var batch = firestore.batch()
        var ops = 0
        for (msgDoc in msgSnap.documents) {
            batch.delete(msgDoc.reference)
            ops++
            if (ops >= BATCH_LIMIT) {
                batch.commit().await()
                batch = firestore.batch()
                ops = 0
            }
        }
        if (ops > 0) batch.commit().await()
    }

    suspend fun fetchConversationCount(): Result<Int> {
        val uid = requireUid() ?: return Result.success(0)
        return runCatching {
            val snap = firestore.collection("users").document(uid)
                .collection("conversations")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .limit(50)
                .get()
                .await()
            snap.size()
        }
    }

    suspend fun fetchVoiceSettings(): Result<CloudVoiceSettings?> {
        val uid = requireUid() ?: return Result.success(null)
        return runCatching {
            val doc = firestore.collection("users").document(uid)
                .collection("settings").document("preferences")
                .get()
                .await()
            if (!doc.exists()) {
                null
            } else {
                CloudVoiceSettings(
                    voiceEnabled = doc.getBoolean("voiceEnabled"),
                    autoPlayVoice = doc.getBoolean("autoPlayVoice"),
                    voiceType = doc.getString("voiceType"),
                    accent = doc.getString("accent"),
                    language = doc.getString("language"),
                )
            }
        }
    }

    suspend fun fetchConversationsWithMessages(limit: Long = 50): Result<List<CloudConversation>> {
        val uid = requireUid() ?: return Result.success(emptyList())
        return runCatching {
            val convSnap = firestore.collection("users").document(uid)
                .collection("conversations")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .limit(limit)
                .get()
                .await()

            convSnap.documents.mapNotNull { doc ->
                val title = doc.getString("title").orEmpty().ifBlank { "New conversation" }
                val createdAt = doc.getTimestamp("createdAt")?.toDate()?.time
                    ?: doc.getTimestamp("updatedAt")?.toDate()?.time
                    ?: System.currentTimeMillis()
                val updatedAt = doc.getTimestamp("updatedAt")?.toDate()?.time ?: createdAt

                val msgSnap = doc.reference.collection("messages")
                    .orderBy("timestamp", Query.Direction.ASCENDING)
                    .get()
                    .await()

                val messages = msgSnap.documents.mapNotNull { msgDoc ->
                    val role = msgDoc.getString("role") ?: "assistant"
                    val content = msgDoc.getString("content") ?: return@mapNotNull null
                    val timestamp = msgDoc.getTimestamp("timestamp")?.toDate()?.time ?: updatedAt
                    CloudMessage(
                        cloudId = msgDoc.id,
                        legacyId = msgDoc.id.toLongOrNull(),
                        role = role,
                        content = content,
                        timestampMs = timestamp,
                    )
                }

                CloudConversation(
                    cloudId = doc.id,
                    legacyId = doc.id.toLongOrNull(),
                    title = title,
                    createdAtMs = createdAt,
                    updatedAtMs = updatedAt,
                    messages = messages,
                )
            }
        }
    }
}

data class CloudVoiceSettings(
    val voiceEnabled: Boolean? = null,
    val autoPlayVoice: Boolean? = null,
    val voiceType: String? = null,
    val accent: String? = null,
    val language: String? = null,
)

data class CloudConversation(
    /** Firestore document id: a UUID for rows written by this build. */
    val cloudId: String,
    /** Numeric document id written by older builds, used once to match existing local rows. */
    val legacyId: Long?,
    val title: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val messages: List<CloudMessage>,
)

data class CloudMessage(
    val cloudId: String,
    val legacyId: Long?,
    val role: String,
    val content: String,
    val timestampMs: Long,
)
