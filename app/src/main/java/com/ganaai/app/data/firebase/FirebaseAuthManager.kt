package com.ganaai.app.data.firebase

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await

/**
 * Lightweight Firebase Authentication wrapper with persistent session tracking.
 * Supports Email/Password sign-up, login, password reset, display-name updates,
 * and clean logout. All errors map to clear, user-friendly messages.
 */
class FirebaseAuthManager(context: Context) {
    private val isConfigured = FirebaseAvailability.isConfigured(context)

    /** Null in builds without app/google-services.json; the app then runs local-only. */
    private val auth: FirebaseAuth? by lazy { FirebaseAvailability.authOrNull(context) }

    private val _currentUser = MutableStateFlow(if (isConfigured) auth?.currentUser else null)
    val currentUser: StateFlow<FirebaseUser?> = _currentUser.asStateFlow()

    private val authListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        _currentUser.value = firebaseAuth.currentUser
    }

    init {
        if (isConfigured) auth?.addAuthStateListener(authListener)
    }

    /** False when this build has no Firebase configuration; sign-in and sync are off. */
    val isAvailable: Boolean
        get() = isConfigured

    val userId: String?
        get() = auth?.currentUser?.uid

    val isSignedIn: Boolean
        get() = auth?.currentUser != null

    suspend fun signUpWithEmail(
        displayName: String,
        email: String,
        password: String,
    ): Result<FirebaseUser> {
        val auth = this.auth
            ?: return Result.failure(IllegalStateException(FirebaseAvailability.UNAVAILABLE_MESSAGE))
        val cleanName = displayName.trim()
        val cleanEmail = email.trim()
        if (cleanName.isBlank()) {
            return Result.failure(IllegalArgumentException("Please enter your name."))
        }
        if (cleanEmail.isBlank() || !cleanEmail.contains("@")) {
            return Result.failure(IllegalArgumentException("Please enter a valid email address."))
        }
        if (password.length < 6) {
            return Result.failure(IllegalArgumentException("Password must be at least 6 characters."))
        }

        return try {
            val result = auth.createUserWithEmailAndPassword(cleanEmail, password).await()
            val user = result.user
                ?: return Result.failure(IllegalStateException("Account creation did not return a user."))

            val profileUpdate = UserProfileChangeRequest.Builder()
                .setDisplayName(cleanName)
                .build()
            user.updateProfile(profileUpdate).await()
            _currentUser.value = auth.currentUser ?: user
            Result.success(user)
        } catch (e: Exception) {
            Result.failure(Exception(describeAuthError(e)))
        }
    }

    suspend fun signInWithEmail(
        email: String,
        password: String,
    ): Result<FirebaseUser> {
        val auth = this.auth
            ?: return Result.failure(IllegalStateException(FirebaseAvailability.UNAVAILABLE_MESSAGE))
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank() || !cleanEmail.contains("@")) {
            return Result.failure(IllegalArgumentException("Please enter a valid email address."))
        }
        if (password.isBlank()) {
            return Result.failure(IllegalArgumentException("Please enter your password."))
        }

        return try {
            val result = auth.signInWithEmailAndPassword(cleanEmail, password).await()
            val user = result.user
                ?: return Result.failure(IllegalStateException("Sign-in did not return a user."))
            _currentUser.value = user
            Result.success(user)
        } catch (e: Exception) {
            Result.failure(Exception(describeAuthError(e)))
        }
    }

    suspend fun signInWithGoogleIdToken(idToken: String): Result<FirebaseUser> {
        val auth = this.auth
            ?: return Result.failure(IllegalStateException(FirebaseAvailability.UNAVAILABLE_MESSAGE))
        val cleanToken = idToken.trim()
        if (cleanToken.isBlank()) {
            return Result.failure(IllegalArgumentException("Google sign-in token was empty."))
        }
        return try {
            val credential = GoogleAuthProvider.getCredential(cleanToken, null)
            val result = auth.signInWithCredential(credential).await()
            val user = result.user
                ?: return Result.failure(IllegalStateException("Google sign-in did not return a user."))
            _currentUser.value = user
            Result.success(user)
        } catch (e: Exception) {
            Result.failure(Exception(describeAuthError(e)))
        }
    }

    suspend fun sendPasswordReset(email: String): Result<Unit> {
        val auth = this.auth
            ?: return Result.failure(IllegalStateException(FirebaseAvailability.UNAVAILABLE_MESSAGE))
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank() || !cleanEmail.contains("@")) {
            return Result.failure(IllegalArgumentException("Please enter a valid email address."))
        }
        return try {
            auth.sendPasswordResetEmail(cleanEmail).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(describeAuthError(e)))
        }
    }

    fun signOut() {
        auth?.signOut()
        _currentUser.value = null
    }

    private fun describeAuthError(error: Exception): String {
        val code = (error as? FirebaseAuthException)?.errorCode
        return when (code) {
            "ERROR_INVALID_EMAIL" -> "That email address doesn't look valid."
            "ERROR_WRONG_PASSWORD", "ERROR_INVALID_CREDENTIAL" -> "Incorrect email or password."
            "ERROR_USER_NOT_FOUND" -> "No account found for that email."
            "ERROR_EMAIL_ALREADY_IN_USE" -> "An account with this email already exists."
            "ERROR_WEAK_PASSWORD" -> "Password is too weak. Use at least 6 characters."
            "ERROR_TOO_MANY_REQUESTS" -> "Too many attempts. Please wait a moment and try again."
            "ERROR_NETWORK_REQUEST_FAILED" -> "Network error. Check your internet connection."
            else -> error.localizedMessage?.take(140) ?: "Authentication failed. Please try again."
        }
    }
}
