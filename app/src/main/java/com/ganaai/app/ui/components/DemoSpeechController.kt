package com.ganaai.app.ui.components

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID

/**
 * Lightweight Android TextToSpeech wrapper used solely for the temporary "Demo reply" preview.
 * Falls back gracefully via callbacks if TTS is unavailable on the device/emulator.
 */
class DemoSpeechController(context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var isReady = false
    private var tts: TextToSpeech? = null
    private var activeUtteranceId: String? = null
    private var onStartCb: (() -> Unit)? = null
    private var onWordPulseCb: (() -> Unit)? = null
    private var onFinishCb: (() -> Unit)? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.US
                tts?.setPitch(1.22f)
                tts?.setSpeechRate(1.02f)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        if (utteranceId == activeUtteranceId) {
                            mainHandler.post { onStartCb?.invoke() }
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == activeUtteranceId) {
                            mainHandler.post {
                                activeUtteranceId = null
                                onFinishCb?.invoke()
                            }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (utteranceId == activeUtteranceId) {
                            mainHandler.post {
                                activeUtteranceId = null
                                onFinishCb?.invoke()
                            }
                        }
                    }

                    override fun onRangeStart(
                        utteranceId: String?,
                        start: Int,
                        end: Int,
                        frame: Int,
                    ) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && utteranceId == activeUtteranceId) {
                            mainHandler.post { onWordPulseCb?.invoke() }
                        }
                    }
                })
                isReady = true
            }
        }
    }

    /**
     * Plays a short spoken reply via Android TTS.
     * Returns true if TTS playback started, or false if the caller should rely on the fallback timer.
     */
    fun speak(
        text: String,
        speechRate: Float = 1.02f,
        pitch: Float = 1.22f,
        muted: Boolean = false,
        onStart: () -> Unit,
        onWordPulse: () -> Unit,
        onFinish: () -> Unit,
    ): Boolean {
        stop()
        if (muted) {
            return false
        }
        onStartCb = onStart
        onWordPulseCb = onWordPulse
        onFinishCb = onFinish

        val engine = tts
        if (!isReady || engine == null) {
            return false
        }

        engine.setSpeechRate(speechRate.coerceIn(0.6f, 1.6f))
        engine.setPitch(pitch.coerceIn(0.8f, 1.5f))

        val utteranceId = UUID.randomUUID().toString()
        activeUtteranceId = utteranceId
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (result == TextToSpeech.ERROR) {
            activeUtteranceId = null
            return false
        }
        return true
    }

    fun stop() {
        activeUtteranceId = null
        onStartCb = null
        onWordPulseCb = null
        onFinishCb = null
        try {
            tts?.stop()
        } catch (_: Exception) {
            // Safe no-op if engine is shutting down
        }
    }

    fun shutdown() {
        stop()
        try {
            tts?.shutdown()
        } catch (_: Exception) {
            // Safe no-op
        }
        tts = null
        isReady = false
    }
}
