package com.ganaai.app

import android.app.Application
import com.ganaai.app.ai.GanaAssistantEngine
import com.ganaai.app.data.db.GanaDatabase
import com.ganaai.app.data.firebase.FirebaseAuthManager
import com.ganaai.app.data.firebase.FirestoreSyncRepository
import com.ganaai.app.data.prefs.GanaPreferencesRepository
import com.ganaai.app.data.repository.ChatRepository
import com.ganaai.app.integrations.SpotifyManager
import com.ganaai.app.updater.AppUpdateManager

/**
 * Lightweight Application class wiring local storage, Firebase Auth & Firestore sync,
 * the AI assistant engine, Spotify App Remote, and the manual update manager.
 */
class GanaApplication : Application() {
    val database: GanaDatabase by lazy { GanaDatabase.getInstance(this) }
    val authManager: FirebaseAuthManager by lazy { FirebaseAuthManager(this) }
    val firestoreSync: FirestoreSyncRepository by lazy { FirestoreSyncRepository(this) }
    val chatRepository: ChatRepository by lazy {
        ChatRepository(chatDao = database.chatDao(), firestoreSync = firestoreSync).also { repository ->
            // Seed the owner from the restored Firebase session. The floating overlay can run
            // without the dashboard ever being composed, and its chats must land in the same
            // account bucket as the rest of the history.
            runCatching { repository.setOwnerUid(authManager.userId) }
        }
    }
    val preferencesRepository: GanaPreferencesRepository by lazy { GanaPreferencesRepository(this) }
    val assistantEngine: GanaAssistantEngine by lazy { GanaAssistantEngine() }
    val spotifyManager: SpotifyManager by lazy { SpotifyManager(this) }
    val updateManager: AppUpdateManager by lazy { AppUpdateManager(this) }

    override fun onCreate() {
        super.onCreate()
        // Remove any leftover temporary update APK from previous runs
        updateManager.cleanupOldApks()
    }
}
