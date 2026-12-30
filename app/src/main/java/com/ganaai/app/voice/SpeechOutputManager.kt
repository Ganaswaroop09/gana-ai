package com.ganaai.app.voice

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID

class SpeechOutputManager(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var engine: TextToSpeech? = null
    private var isReady = false
    private var activeId: String? = null
    private var onStartCb: (() -> Unit)? = null
    private var onPulseCb: (() -> Unit)? = null
    private var onDoneCb: (() -> Unit)? = null

    init {
        engine = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                engine?.language = Locale.getDefault()
                engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        if (utteranceId == activeId) {
                            mainHandler.post { onStartCb?.invoke() }
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == activeId) {
                            mainHandler.post {
                                activeId = null
                                val cb = onDoneCb
                                clearCallbacks()
                                cb?.invoke()
                            }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (utteranceId == activeId) {
                            mainHandler.post {
                                activeId = null
                                val cb = onDoneCb
                                clearCallbacks()
                                cb?.invoke()
                            }
                        }
                    }

                    override fun onRangeStart(
                        utteranceId: String?,
                        start: Int,
                        end: Int,
                        frame: Int,
                    ) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && utteranceId == activeId) {
                            mainHandler.post { onPulseCb?.invoke() }
                        }
                    }
                })
                isReady = true
            }
        }
    }

    fun speak(
        text: String,
        speechRate: Float,
        pitch: Float,
        muted: Boolean,
        onStart: () -> Unit,
        onWordPulse: () -> Unit,
        onFinished: () -> Unit,
    ): Boolean {
        stop()
        if (muted || text.isBlank()) {
            return false
        }
        val tts = engine ?: return false
        if (!isReady) {
            return false
        }

        onStartCb = onStart
        onPulseCb = onWordPulse
        onDoneCb = onFinished

        tts.setSpeechRate(speechRate.coerceIn(0.6f, 1.6f))
        tts.setPitch(pitch.coerceIn(0.8f, 1.5f))

        val id = UUID.randomUUID().toString()
        activeId = id
        val res = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
        if (res == TextToSpeech.ERROR) {
            activeId = null
            clearCallbacks()
            return false
        }
        return true
    }

    fun stop() {
        activeId = null
        clearCallbacks()
        try {
            engine?.stop()
        } catch (_: Exception) {
        }
    }

    fun shutdown() {
        stop()
        try {
            engine?.shutdown()
        } catch (_: Exception) {
        }
        engine = null
        isReady = false
    }

    private fun clearCallbacks() {
        onStartCb = null
        onPulseCb = null
        onDoneCb = null
    }
}
