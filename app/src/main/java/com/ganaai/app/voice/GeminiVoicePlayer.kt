package com.ganaai.app.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class VoicePlaybackStatus {
    IDLE,
    LOADING,
    PLAYING,
    PAUSED,
    ERROR,
}

data class VoicePlaybackState(
    val activeMessageId: Long? = null,
    val status: VoicePlaybackStatus = VoicePlaybackStatus.IDLE,
    val errorMessage: String? = null,
)

/**
 * Plays Gemini TTS WAV responses with caching and full playback controls:
 * play, pause, resume, replay (instant from cache), and stop.
 * Never crashes text chat if network or audio playback fails.
 */
class GeminiVoicePlayer(
    context: Context,
    private val ttsClient: GeminiTtsClient = GeminiTtsClient(),
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val cacheDir = File(appContext.cacheDir, "gemini_tts_cache").apply { mkdirs() }

    private var mediaPlayer: MediaPlayer? = null
    private var loadedMessageId: Long? = null
    private var activeJob: Job? = null

    private val _state = MutableStateFlow(VoicePlaybackState())
    val state: StateFlow<VoicePlaybackState> = _state.asStateFlow()

    fun toggleOrPlay(messageId: Long, text: String) {
        val current = _state.value
        if (current.activeMessageId == messageId) {
            when (current.status) {
                VoicePlaybackStatus.PLAYING -> pause()
                VoicePlaybackStatus.PAUSED -> resume()
                VoicePlaybackStatus.LOADING -> stop()
                VoicePlaybackStatus.IDLE, VoicePlaybackStatus.ERROR -> startPlay(messageId, text)
            }
        } else {
            startPlay(messageId, text)
        }
    }

    fun play(messageId: Long, text: String) {
        startPlay(messageId, text)
    }

    fun replay(messageId: Long, text: String) {
        val mp = mediaPlayer
        if (loadedMessageId == messageId && mp != null) {
            try {
                mp.seekTo(0)
                mp.start()
                _state.value = VoicePlaybackState(
                    activeMessageId = messageId,
                    status = VoicePlaybackStatus.PLAYING,
                )
                return
            } catch (_: Exception) {
            }
        }
        startPlay(messageId, text)
    }

    fun pause() {
        val current = _state.value
        val mp = mediaPlayer ?: return
        if (current.status == VoicePlaybackStatus.PLAYING) {
            try {
                mp.pause()
                _state.value = current.copy(status = VoicePlaybackStatus.PAUSED)
            } catch (_: Exception) {
            }
        }
    }

    fun resume() {
        val current = _state.value
        val mp = mediaPlayer ?: return
        if (current.status == VoicePlaybackStatus.PAUSED) {
            try {
                mp.start()
                _state.value = current.copy(status = VoicePlaybackStatus.PLAYING)
            } catch (_: Exception) {
            }
        }
    }

    fun stop() {
        activeJob?.cancel()
        activeJob = null
        releasePlayer()
        _state.value = VoicePlaybackState()
    }

    fun release() {
        stop()
        scope.cancel()
    }

    /**
     * Keeps the spoken-audio cache bounded. Every reply used to write a new wav file into
     * cacheDir and nothing ever deleted one, so the cache grew for the life of the install.
     */
    private fun pruneCache(maxFiles: Int = MAX_CACHE_FILES, maxAgeMs: Long = CACHE_MAX_AGE_MS) {
        try {
            val now = System.currentTimeMillis()
            cacheDir.listFiles()
                ?.sortedByDescending { it.lastModified() }
                ?.forEachIndexed { index, file ->
                    if (index >= maxFiles || now - file.lastModified() > maxAgeMs) {
                        file.delete()
                    }
                }
        } catch (_: Exception) {
            // Cache pruning must never break playback.
        }
    }

    private fun startPlay(messageId: Long, text: String) {
        activeJob?.cancel()
        releasePlayer()

        pruneCache()
        val cacheFile = File(cacheDir, "tts_$messageId.wav")
        if (cacheFile.exists() && cacheFile.length() > 44L) {
            playFile(messageId, cacheFile)
            return
        }

        _state.value = VoicePlaybackState(
            activeMessageId = messageId,
            status = VoicePlaybackStatus.LOADING,
        )

        activeJob = scope.launch {
            when (val result = ttsClient.synthesize(text)) {
                is GeminiTtsResult.Success -> {
                    try {
                        cacheFile.writeBytes(result.audioBytes)
                        playFile(messageId, cacheFile)
                    } catch (_: Exception) {
                        _state.value = VoicePlaybackState(
                            activeMessageId = messageId,
                            status = VoicePlaybackStatus.ERROR,
                            errorMessage = "Could not save audio for playback.",
                        )
                    }
                }
                is GeminiTtsResult.MissingApiKey -> setError(messageId, result.message)
                is GeminiTtsResult.Offline -> setError(messageId, result.message)
                is GeminiTtsResult.RateLimited -> setError(messageId, result.message)
                is GeminiTtsResult.Timeout -> setError(messageId, result.message)
                is GeminiTtsResult.ApiError -> setError(messageId, result.message)
            }
        }
    }

    private fun playFile(messageId: Long, file: File) {
        releasePlayer()
        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                setDataSource(file.absolutePath)
                setOnPreparedListener { player ->
                    if (loadedMessageId == messageId) {
                        player.start()
                        _state.value = VoicePlaybackState(
                            activeMessageId = messageId,
                            status = VoicePlaybackStatus.PLAYING,
                        )
                    }
                }
                setOnCompletionListener {
                    if (loadedMessageId == messageId) {
                        _state.value = VoicePlaybackState(
                            activeMessageId = messageId,
                            status = VoicePlaybackStatus.IDLE,
                        )
                    }
                }
                setOnErrorListener { _, _, _ ->
                    if (loadedMessageId == messageId) {
                        setError(messageId, "Audio playback failed on this device.")
                    }
                    true
                }
                prepareAsync()
            }
            loadedMessageId = messageId
            mediaPlayer = mp
        } catch (_: Exception) {
            setError(messageId, "Could not start audio playback.")
        }
    }

    private fun setError(messageId: Long, message: String) {
        releasePlayer()
        _state.value = VoicePlaybackState(
            activeMessageId = messageId,
            status = VoicePlaybackStatus.ERROR,
            errorMessage = message,
        )
    }

    private companion object {
        const val MAX_CACHE_FILES = 12
        const val CACHE_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
    }

    private fun releasePlayer() {
        loadedMessageId = null
        val mp = mediaPlayer ?: return
        mediaPlayer = null
        try {
            mp.stop()
        } catch (_: Exception) {
        }
        try {
            mp.reset()
        } catch (_: Exception) {
        }
        try {
            mp.release()
        } catch (_: Exception) {
        }
    }
}
