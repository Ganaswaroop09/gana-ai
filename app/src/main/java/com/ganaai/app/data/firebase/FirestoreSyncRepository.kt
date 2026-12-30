package com.ganaai.app.data.firebase

import com.ganaai.app.data.prefs.GanaPreferences
import com.ganaai.app.voice.GeminiTtsClient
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
 * - users/{userId}/conversations/{conversationId}
 *     title, createdAt, updatedAt
 * - users/{userId}/conversations/{conversationId}/messages/{messageId}
 *     role, content, timestamp
 * - users/{userId}/settings/preferences
 *     voiceEnabled, voiceType, accent, language
 *
 * Every operation validates an active authenticated user before accessing Firestore.
 * Room remains the fast local offline cache so the app never breaks offline.
 */
class FirestoreSyncRepository(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance(),
) {
    private fun requireUid(): String? = auth.currentUser?.uid

    suspend fun syncUserProfile(
        user: FirebaseUser? = auth.currentUser,
        displayNameOverride: String? = null,
        preferences: GanaPreferences = GanaPreferences(),
    ): Result<Unit> {
        val activeUser = user ?: return Result.failure(IllegalStateException("Not signed in."))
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
        localConversationId: Long,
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
                .collection("conversations").document(localConversationId.toString())
                .set(data, SetOptions.merge())
                .await()
            Unit
        }
    }

    suspend fun syncMessage(
        localConversationId: Long,
        localMessageId: Long,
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
                .collection("conversations").document(localConversationId.toString())
            convRef.collection("messages").document(localMessageId.toString())
                .set(data, SetOptions.merge())
                .await()
            convRef.set(mapOf("updatedAt" to FieldValue.serverTimestamp()), SetOptions.merge()).await()
            Unit
        }
    }

    suspend fun deleteConversation(localConversationId: Long): Result<Unit> {
        val uid = requireUid() ?: return Result.success(Unit)
        return runCatching {
            firestore.collection("users").document(uid)
                .collection("conversations").document(localConversationId.toString())
                .delete()
                .await()
            Unit
        }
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
                val convId = doc.id.toLongOrNull() ?: return@mapNotNull null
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
                    val msgId = msgDoc.id.toLongOrNull() ?: return@mapNotNull null
                    val role = msgDoc.getString("role") ?: "assistant"
                    val content = msgDoc.getString("content") ?: return@mapNotNull null
                    val timestamp = msgDoc.getTimestamp("timestamp")?.toDate()?.time ?: updatedAt
                    CloudMessage(
                        id = msgId,
                        role = role,
                        content = content,
                        timestampMs = timestamp,
                    )
                }

                CloudConversation(
                    id = convId,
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
    val id: Long,
    val title: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val messages: List<CloudMessage>,
)

data class CloudMessage(
    val id: Long,
    val role: String,
    val content: String,
    val timestampMs: Long,
)
