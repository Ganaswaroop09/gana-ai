package com.ganaai.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.ganaPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "gana_preferences",
)

/**
 * Lightweight DataStore repository persisting Voice and Pipo Appearance settings.
 */
class GanaPreferencesRepository(private val context: Context) {
    private object Keys {
        val VOICE_MUTED = booleanPreferencesKey("voice_muted")
        val AUTO_PLAY_VOICE = booleanPreferencesKey("auto_play_voice")
        val VOICE_SPEECH_RATE = floatPreferencesKey("voice_speech_rate")
        val VOICE_PITCH = floatPreferencesKey("voice_pitch")
        val PIPO_IDLE_ANIMATION = booleanPreferencesKey("pipo_idle_animation")
        val PIPO_FLOATING_SIZE_DP = floatPreferencesKey("pipo_floating_size_dp")
        val PIPO_SNAP_TO_EDGE = booleanPreferencesKey("pipo_snap_to_edge")
        val SCREEN_USE_TEXT = booleanPreferencesKey("screen_use_text")
        val SCREEN_USE_SCREENSHOT = booleanPreferencesKey("screen_use_screenshot")
    }

    val preferences: Flow<GanaPreferences> = context.ganaPreferencesDataStore.data
        .catch { error ->
            // A corrupted or unreadable preferences file used to crash the overlay service,
            // which collects this flow in a SupervisorJob scope. Fall back to defaults instead.
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { prefs ->
        GanaPreferences(
            voiceMuted = prefs[Keys.VOICE_MUTED] ?: false,
            autoPlayVoice = prefs[Keys.AUTO_PLAY_VOICE] ?: true,
            voiceSpeechRate = (prefs[Keys.VOICE_SPEECH_RATE] ?: 1.02f).coerceIn(0.6f, 1.6f),
            voicePitch = (prefs[Keys.VOICE_PITCH] ?: 1.22f).coerceIn(0.8f, 1.5f),
            pipoIdleAnimationEnabled = prefs[Keys.PIPO_IDLE_ANIMATION] ?: true,
            pipoFloatingSizeDp = (prefs[Keys.PIPO_FLOATING_SIZE_DP] ?: 92f).coerceIn(72f, 128f),
            pipoSnapToEdge = prefs[Keys.PIPO_SNAP_TO_EDGE] ?: true,
            screenUseText = prefs[Keys.SCREEN_USE_TEXT] ?: true,
            screenUseScreenshot = prefs[Keys.SCREEN_USE_SCREENSHOT] ?: true,
        )
    }

    suspend fun setVoiceMuted(muted: Boolean) {
        context.ganaPreferencesDataStore.edit { it[Keys.VOICE_MUTED] = muted }
    }

    suspend fun setAutoPlayVoice(enabled: Boolean) {
        context.ganaPreferencesDataStore.edit { it[Keys.AUTO_PLAY_VOICE] = enabled }
    }

    suspend fun setVoiceSpeechRate(rate: Float) {
        context.ganaPreferencesDataStore.edit { it[Keys.VOICE_SPEECH_RATE] = rate.coerceIn(0.6f, 1.6f) }
    }

    suspend fun setVoicePitch(pitch: Float) {
        context.ganaPreferencesDataStore.edit { it[Keys.VOICE_PITCH] = pitch.coerceIn(0.8f, 1.5f) }
    }

    suspend fun setPipoIdleAnimationEnabled(enabled: Boolean) {
        context.ganaPreferencesDataStore.edit { it[Keys.PIPO_IDLE_ANIMATION] = enabled }
    }

    suspend fun setPipoFloatingSizeDp(sizeDp: Float) {
        context.ganaPreferencesDataStore.edit { it[Keys.PIPO_FLOATING_SIZE_DP] = sizeDp.coerceIn(72f, 128f) }
    }

    suspend fun setPipoSnapToEdge(enabled: Boolean) {
        context.ganaPreferencesDataStore.edit { it[Keys.PIPO_SNAP_TO_EDGE] = enabled }
    }

    suspend fun setScreenUseText(enabled: Boolean) {
        context.ganaPreferencesDataStore.edit { it[Keys.SCREEN_USE_TEXT] = enabled }
    }

    suspend fun setScreenUseScreenshot(enabled: Boolean) {
        context.ganaPreferencesDataStore.edit { it[Keys.SCREEN_USE_SCREENSHOT] = enabled }
    }
}
