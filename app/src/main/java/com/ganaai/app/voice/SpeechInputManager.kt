package com.ganaai.app.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale

/**
 * Manages a single reusable [SpeechRecognizer] instance for reliable sequential
 * voice commands without leaking or creating duplicate recognizer bindings.
 *
 * Key guarantees:
 * - All SpeechRecognizer calls run on the main thread.
 * - Prefers Android 12+ on-device recognition when available to avoid the
 *   loud cloud recognition start/stop chime on most devices, with safe fallback
 *   to the standard system recognizer.
 * - Uses an incrementing session token so stale callbacks from a previous command
 *   can never affect or cancel a new listening session.
 * - Never calls destroy() synchronously inside onResults()/onError() callbacks.
 * - Never alters global device volume or suppresses system microphone indicators.
 */
class SpeechInputManager(private val context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var recognizer: SpeechRecognizer? = null
    private var usingOnDevice = false
    private var disableOnDeviceFallback = false
    private var needsRecreate = false
    private var listening = false
    private var sessionToken = 0L

    private var onReadyCb: (() -> Unit)? = null
    private var onRmsChangedCb: ((Float) -> Unit)? = null
    private var onPartialResultCb: ((String) -> Unit)? = null
    private var onResultCb: ((String) -> Unit)? = null
    private var onErrorCb: ((String) -> Unit)? = null

    val isListening: Boolean
        get() = listening

    fun isAvailable(): Boolean =
        SpeechRecognizer.isRecognitionAvailable(appContext) ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext))

    fun startOneShot(
        onReady: () -> Unit,
        onRmsChanged: (Float) -> Unit,
        onPartialResult: (String) -> Unit,
        onResult: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        runOnMain {
            // Cancel any in-flight listen cleanly without destroying the reusable instance.
            cancelActiveSessionLocked()

            if (!isAvailable()) {
                onError("Speech recognition isn't available on this phone.")
                return@runOnMain
            }

            if (needsRecreate) {
                destroyRecognizerLocked()
                needsRecreate = false
            }

            val sr = ensureRecognizerLocked()
            if (sr == null) {
                onError("Could not start the speech recognizer.")
                return@runOnMain
            }

            val token = ++sessionToken
            listening = true
            onReadyCb = onReady
            onRmsChangedCb = onRmsChanged
            onPartialResultCb = onPartialResult
            onResultCb = onResult
            onErrorCb = onError

            sr.setRecognitionListener(createListener(token))

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            }

            try {
                sr.startListening(intent)
            } catch (_: SecurityException) {
                clearSessionStateLocked()
                onError("Microphone permission is required to listen.")
            } catch (_: Exception) {
                // Force a clean rebuild (and fallback to standard recognizer if on-device threw).
                clearSessionStateLocked()
                if (usingOnDevice) {
                    disableOnDeviceFallback = true
                }
                needsRecreate = true
                onError("Could not start listening right now.")
            }
        }
    }

    /**
     * Stops the current listening session and ignores any late callbacks from it,
     * while keeping the single [SpeechRecognizer] instance ready for the next command.
     */
    fun stop() {
        runOnMain {
            cancelActiveSessionLocked()
        }
    }

    /**
     * Permanently destroys the underlying [SpeechRecognizer] instance.
     * Call only from Service.onDestroy().
     */
    fun destroy() {
        runOnMain {
            cancelActiveSessionLocked()
            destroyRecognizerLocked()
        }
    }

    private fun ensureRecognizerLocked(): SpeechRecognizer? {
        recognizer?.let { return it }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !disableOnDeviceFallback &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
        ) {
            try {
                return SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext).also {
                    recognizer = it
                    usingOnDevice = true
                }
            } catch (_: Exception) {
                disableOnDeviceFallback = true
            }
        }

        return try {
            SpeechRecognizer.createSpeechRecognizer(appContext).also {
                recognizer = it
                usingOnDevice = false
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun cancelActiveSessionLocked() {
        sessionToken++
        val wasListening = listening
        clearSessionStateLocked()
        if (wasListening) {
            try {
                recognizer?.cancel()
            } catch (_: Exception) {
                needsRecreate = true
            }
        }
    }

    private fun destroyRecognizerLocked() {
        val sr = recognizer ?: return
        recognizer = null
        try {
            sr.setRecognitionListener(null)
        } catch (_: Exception) {
        }
        try {
            sr.cancel()
        } catch (_: Exception) {
        }
        try {
            sr.destroy()
        } catch (_: Exception) {
        }
    }

    private fun clearSessionStateLocked() {
        listening = false
        onReadyCb = null
        onRmsChangedCb = null
        onPartialResultCb = null
        onResultCb = null
        onErrorCb = null
    }

    private fun createListener(token: Long): RecognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            mainHandler.post {
                if (token == sessionToken && listening) {
                    onReadyCb?.invoke()
                }
            }
        }

        override fun onBeginningOfSpeech() {}

        override fun onRmsChanged(rmsdB: Float) {
            val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            mainHandler.post {
                if (token == sessionToken && listening) {
                    onRmsChangedCb?.invoke(normalized)
                }
            }
        }

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            mainHandler.post {
                if (token != sessionToken || !listening) return@post

                if (usingOnDevice && (
                        error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                            error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ||
                            error == SpeechRecognizer.ERROR_SERVER ||
                            error == SpeechRecognizer.ERROR_CLIENT
                        )
                ) {
                    disableOnDeviceFallback = true
                    needsRecreate = true
                }

                // Mark fatal recognizer errors so the next session creates a fresh instance
                // OUTSIDE of this callback frame (never destroy inside onError).
                if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                    error == SpeechRecognizer.ERROR_AUDIO ||
                    error == SpeechRecognizer.ERROR_SERVER ||
                    error == SpeechRecognizer.ERROR_CLIENT
                ) {
                    needsRecreate = true
                }

                val callback = onErrorCb
                clearSessionStateLocked()
                callback?.invoke(describeError(error))
            }
        }

        override fun onResults(results: Bundle?) {
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val best = matches?.firstOrNull { it.isNotBlank() }?.trim()
            mainHandler.post {
                if (token != sessionToken || !listening) return@post

                val resultCb = onResultCb
                val errorCb = onErrorCb
                // Release session state cleanly before invoking downstream callbacks
                // so a sequential restart (e.g. "Yes" or follow-up) never collides.
                clearSessionStateLocked()

                if (best != null) {
                    resultCb?.invoke(best)
                } else {
                    errorCb?.invoke("I didn't catch that. Please try again.")
                }
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val partial = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull { it.isNotBlank() }
                ?.trim() ?: return
            mainHandler.post {
                if (token == sessionToken && listening) {
                    onPartialResultCb?.invoke(partial)
                }
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun describeError(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error. Please try again."
        SpeechRecognizer.ERROR_CLIENT -> "Voice listening was cancelled."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is missing."
        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network error during speech recognition."
        SpeechRecognizer.ERROR_NO_MATCH -> "I didn't hear a clear command. Try again."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy. Try again in a moment."
        SpeechRecognizer.ERROR_SERVER -> "Speech service had a problem. Try again."
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected. Tap Pipo to try again."
        else -> "Could not recognize speech. Please try again."
    }
}
