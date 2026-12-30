package com.ganaai.app.integrations

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.ganaai.app.BuildConfig
import com.ganaai.app.actions.ActionResult
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.android.appremote.api.error.AuthenticationFailedException
import com.spotify.android.appremote.api.error.NotLoggedInException
import com.spotify.android.appremote.api.error.OfflineModeException
import com.spotify.android.appremote.api.error.UnsupportedFeatureVersionException
import com.spotify.android.appremote.api.error.UserNotAuthorizedException
import com.spotify.protocol.types.PlayerState
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface SpotifyConnectionState {
    data object NotConfigured : SpotifyConnectionState
    data object SpotifyNotInstalled : SpotifyConnectionState
    data object Disconnected : SpotifyConnectionState
    data object Connecting : SpotifyConnectionState
    data class Connected(
        val trackName: String? = null,
        val artistName: String? = null,
        val isPaused: Boolean = true,
    ) : SpotifyConnectionState

    data class Error(val message: String) : SpotifyConnectionState
}

/**
 * Official Spotify App Remote SDK integration.
 *
 * Configuration:
 * - Reads `SPOTIFY_CLIENT_ID` and `SPOTIFY_REDIRECT_URI` safely from git-ignored
 *   `local.properties` (via BuildConfig). No client secret is ever required or hardcoded.
 *
 * Guarantees:
 * - Uses Spotify's official login & authorization flow (`showAuthView(true)`).
 * - Checks Spotify installation and configuration before attempting connection.
 * - Verifies actual `PlayerState` (`isPaused` / `track`) before reporting that music is playing.
 * - Never emits internal codes like `SPOTIFY_PLAY_OPENED:music` into user-facing chat text.
 */
class SpotifyManager(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var appRemote: SpotifyAppRemote? = null

    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<SpotifyConnectionState> = _state.asStateFlow()

    val isConfigured: Boolean
        get() = BuildConfig.SPOTIFY_CLIENT_ID.trim().isNotBlank()

    val isSpotifyInstalled: Boolean
        get() = try {
            appContext.packageManager.getLaunchIntentForPackage(SPOTIFY_PACKAGE) != null
        } catch (_: Exception) {
            false
        }

    val isConnected: Boolean
        get() = appRemote?.isConnected == true

    private fun initialState(): SpotifyConnectionState = when {
        !isConfigured -> SpotifyConnectionState.NotConfigured
        !isSpotifyInstalled -> SpotifyConnectionState.SpotifyNotInstalled
        else -> SpotifyConnectionState.Disconnected
    }

    fun refreshAvailability() {
        if (isConnected) return
        _state.value = initialState()
    }

    /**
     * Launches the official Spotify App Remote authorization flow.
     */
    fun connect(onResult: ((Boolean, String) -> Unit)? = null) {
        if (!isConfigured) {
            val msg = "Spotify Client ID isn't configured yet. Add SPOTIFY_CLIENT_ID to local.properties."
            _state.value = SpotifyConnectionState.NotConfigured
            onResult?.invoke(false, msg)
            return
        }
        if (!isSpotifyInstalled) {
            val msg = "Spotify isn't installed on this phone."
            _state.value = SpotifyConnectionState.SpotifyNotInstalled
            onResult?.invoke(false, msg)
            return
        }

        if (isConnected) {
            subscribeToPlayerState()
            onResult?.invoke(true, "Spotify is connected.")
            return
        }

        _state.value = SpotifyConnectionState.Connecting
        val params = ConnectionParams.Builder(BuildConfig.SPOTIFY_CLIENT_ID.trim())
            .setRedirectUri(BuildConfig.SPOTIFY_REDIRECT_URI.trim())
            .showAuthView(true)
            .build()

        try {
            SpotifyAppRemote.connect(
                appContext,
                params,
                object : Connector.ConnectionListener {
                    override fun onConnected(remote: SpotifyAppRemote) {
                        appRemote = remote
                        prefs.edit().putBoolean(KEY_AUTHORIZED_BEFORE, true).apply()
                        _state.value = SpotifyConnectionState.Connected()
                        subscribeToPlayerState()
                        Log.d(TAG, "Spotify App Remote connected")
                        onResult?.invoke(true, "Connected to Spotify.")
                    }

                    override fun onFailure(error: Throwable) {
                        appRemote = null
                        val friendly = describeSpotifyError(error)
                        _state.value = SpotifyConnectionState.Error(friendly)
                        Log.w(TAG, "Spotify connect failed: ${error.javaClass.simpleName}")
                        onResult?.invoke(false, friendly)
                    }
                },
            )
        } catch (e: Exception) {
            appRemote = null
            val friendly = describeSpotifyError(e)
            _state.value = SpotifyConnectionState.Error(friendly)
            onResult?.invoke(false, friendly)
        }
    }

    fun disconnect() {
        val current = appRemote
        appRemote = null
        prefs.edit().putBoolean(KEY_AUTHORIZED_BEFORE, false).apply()
        if (current != null) {
            try {
                SpotifyAppRemote.disconnect(current)
            } catch (_: Exception) {
            }
        }
        _state.value = initialState()
    }

    private fun subscribeToPlayerState() {
        val remote = appRemote ?: return
        try {
            remote.playerApi.subscribeToPlayerState()
                .setEventCallback { ps ->
                    _state.value = SpotifyConnectionState.Connected(
                        trackName = ps.track?.name,
                        artistName = ps.track?.artist?.name,
                        isPaused = ps.isPaused,
                    )
                }
        } catch (_: Exception) {
        }
    }

    fun playMusic(rawQuery: String): ActionResult {
        val query = rawQuery.trim()
        if (!isSpotifyInstalled) {
            return ActionResult(false, "Spotify isn't installed on this phone.")
        }
        if (!isConfigured) {
            return ActionResult(
                succeeded = false,
                replyText = "Spotify isn't configured yet. Add SPOTIFY_CLIENT_ID in local.properties and connect Spotify in Settings.",
            )
        }

        val remote = appRemote?.takeIf { it.isConnected }
            ?: return ActionResult(
                succeeded = false,
                replyText = "Spotify isn't connected yet. Open Gana AI Settings and tap Connect Spotify to authorize playback.",
            )

        val lower = query.lowercase(Locale.ROOT)
        val isGenericPlay = lower.isBlank() ||
            lower in setOf("music", "some music", "song", "songs", "a song", "tracks", "playlist", "my music")

        if (isGenericPlay) {
            return try {
                remote.playerApi.resume()
                val verified = fetchPlayerStateBlocking(remote, waitMs = 1200L)
                if (verified != null && !verified.isPaused && verified.track != null) {
                    val trackTitle = verified.track.name
                    val artist = verified.track.artist?.name
                    val label = if (!artist.isNullOrBlank()) "$trackTitle by $artist" else trackTitle
                    ActionResult(
                        succeeded = true,
                        replyText = "Now playing $label on Spotify.",
                        actionSummary = null,
                    )
                } else {
                    ActionResult(
                        succeeded = false,
                        replyText = "Spotify is connected, but no active track started playing. Open Spotify and pick a song once, then I can pause, resume, and skip.",
                        actionSummary = null,
                    )
                }
            } catch (e: Exception) {
                ActionResult(false, describeSpotifyError(e), actionSummary = null)
            }
        }

        // Spotify App Remote SDK plays URIs directly (no free-text search API).
        // Open Spotify's own search screen honestly without claiming playback started.
        val encoded = URLEncoder.encode(query, "UTF-8")
        val searchIntent = Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:$encoded")).apply {
            setPackage(SPOTIFY_PACKAGE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            appContext.startActivity(searchIntent)
            ActionResult(
                succeeded = true,
                replyText = "Opened Spotify search for $query. Tap a track to start playing — once it starts, I can control playback.",
                actionSummary = null,
            )
        } catch (_: Exception) {
            ActionResult(false, "I couldn't open Spotify search for $query.", actionSummary = null)
        }
    }

    fun pause(): ActionResult {
        val remote = appRemote?.takeIf { it.isConnected }
            ?: return ActionResult(false, "Spotify isn't connected. Tap Connect Spotify in Settings.")
        return try {
            remote.playerApi.pause()
            val verified = fetchPlayerStateBlocking(remote, waitMs = 900L)
            if (verified != null && verified.isPaused) {
                ActionResult(true, "Paused Spotify.", actionSummary = null)
            } else {
                ActionResult(true, "Sent pause to Spotify.", actionSummary = null)
            }
        } catch (e: Exception) {
            ActionResult(false, describeSpotifyError(e), actionSummary = null)
        }
    }

    fun resume(): ActionResult {
        val remote = appRemote?.takeIf { it.isConnected }
            ?: return ActionResult(false, "Spotify isn't connected. Tap Connect Spotify in Settings.")
        return try {
            remote.playerApi.resume()
            val verified = fetchPlayerStateBlocking(remote, waitMs = 1100L)
            if (verified != null && !verified.isPaused && verified.track != null) {
                val track = verified.track.name
                ActionResult(true, "Resumed $track on Spotify.", actionSummary = null)
            } else {
                ActionResult(false, "Couldn't confirm Spotify resumed playback. Check that a track is queued in Spotify.", actionSummary = null)
            }
        } catch (e: Exception) {
            ActionResult(false, describeSpotifyError(e), actionSummary = null)
        }
    }

    fun skipNext(): ActionResult {
        val remote = appRemote?.takeIf { it.isConnected }
            ?: return ActionResult(false, "Spotify isn't connected. Tap Connect Spotify in Settings.")
        return try {
            remote.playerApi.skipNext()
            val verified = fetchPlayerStateBlocking(remote, waitMs = 1100L)
            val track = verified?.track?.name
            val msg = if (!track.isNullOrBlank()) "Skipped to $track on Spotify." else "Skipped to the next track on Spotify."
            ActionResult(true, msg, actionSummary = null)
        } catch (e: Exception) {
            ActionResult(false, describeSpotifyError(e), actionSummary = null)
        }
    }

    fun skipPrevious(): ActionResult {
        val remote = appRemote?.takeIf { it.isConnected }
            ?: return ActionResult(false, "Spotify isn't connected. Tap Connect Spotify in Settings.")
        return try {
            remote.playerApi.skipPrevious()
            val verified = fetchPlayerStateBlocking(remote, waitMs = 1100L)
            val track = verified?.track?.name
            val msg = if (!track.isNullOrBlank()) "Playing previous track: $track on Spotify." else "Went back to the previous track on Spotify."
            ActionResult(true, msg, actionSummary = null)
        } catch (e: Exception) {
            ActionResult(false, describeSpotifyError(e), actionSummary = null)
        }
    }

    private fun fetchPlayerStateBlocking(remote: SpotifyAppRemote, waitMs: Long): PlayerState? {
        return try {
            Thread.sleep(250L)
            val latch = CountDownLatch(1)
            val ref = AtomicReference<PlayerState?>(null)
            remote.playerApi.playerState
                .setResultCallback { ps ->
                    ref.set(ps)
                    latch.countDown()
                }
                .setErrorCallback {
                    latch.countDown()
                }
            latch.await(waitMs, TimeUnit.MILLISECONDS)
            ref.get()
        } catch (_: Exception) {
            null
        }
    }

    private fun describeSpotifyError(error: Throwable): String {
        val name = error.javaClass.simpleName
        return when {
            error is NotLoggedInException -> "Please log in to the Spotify app first, then tap Connect Spotify."
            error is UserNotAuthorizedException -> "Spotify authorization was declined or expired. Tap Connect Spotify in Settings to authorize again."
            error is AuthenticationFailedException -> "Spotify authentication failed. Check your Client ID, Redirect URI, and SHA-1 in the Spotify Developer Dashboard."
            error is OfflineModeException -> "Spotify is in offline mode. Connect to the internet or disable offline mode."
            error is UnsupportedFeatureVersionException -> "Please update the Spotify app to the latest version."
            name.contains("CouldNotFindSpotifyApp") -> "Spotify isn't installed on this phone."
            else -> "Could not connect to Spotify right now. Make sure Spotify is installed and signed in."
        }
    }

    companion object {
        const val SPOTIFY_PACKAGE = "com.spotify.music"
        private const val TAG = "GanaSpotify"
        private const val PREFS_NAME = "gana_spotify_prefs"
        private const val KEY_AUTHORIZED_BEFORE = "spotify_authorized_before"
    }
}
