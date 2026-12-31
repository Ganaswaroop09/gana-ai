package com.ganaai.app.data.firebase

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

/**
 * Firebase is optional for local builds. `app/google-services.json` is git-ignored and the
 * google-services plugin is only applied when that file exists, so a build from a clean clone
 * has no FirebaseApp at all. Calling FirebaseAuth.getInstance() or FirebaseFirestore.getInstance()
 * in that state throws "Default FirebaseApp is not initialized in this process", which used to
 * happen during the first composition and stopped the app from opening.
 *
 * Everything that needs Firebase asks here first. When it is absent the app runs local-only:
 * chat history, Pipo and the assistant keep working, and sign-in reports a clear message.
 */
internal object FirebaseAvailability {
    const val UNAVAILABLE_MESSAGE =
        "This build has no Firebase configuration, so sign-in and cloud sync are off. " +
            "Chats still work and stay on this phone."

    fun isConfigured(context: Context): Boolean = runCatching {
        FirebaseApp.getApps(context.applicationContext).isNotEmpty()
    }.getOrDefault(false)

    fun authOrNull(context: Context): FirebaseAuth? = runCatching {
        if (isConfigured(context)) FirebaseAuth.getInstance() else null
    }.getOrNull()

    fun firestoreOrNull(context: Context): FirebaseFirestore? = runCatching {
        if (isConfigured(context)) FirebaseFirestore.getInstance() else null
    }.getOrNull()
}
