package com.ganaai.app.voice

import kotlin.math.min

/**
 * Pure-JVM state machine coordinating continuous hands-free listening for Pipo.
 *
 * Design guarantees:
 * - No automatic listening timer (stays ON until the user manually turns the mic OFF,
 *   says a stop/cancel phrase, dismisses Pipo, opens a game, or turns the screen off).
 * - Shows the initial "Listening… say a command" prompt ONLY on initial manual activation,
 *   never repeating it after subsequent commands or restarts.
 * - Uses incrementing session tokens to prevent duplicate or stale recognition sessions.
 * - Applies adaptive retry backoff for recoverable recognizer errors and cancels retries
 *   immediately when the microphone is turned OFF.
 * - Pauses recognition while Pipo is speaking TTS so Pipo never recognizes its own voice,
 *   then schedules a silent restart after TTS finishes.
 */
class ContinuousListeningController {

    data class StartDecision(
        val token: Long,
        val showInitialPrompt: Boolean,
    )

    sealed interface RetryDecision {
        data class RetryAfter(val token: Long, val delayMs: Long) : RetryDecision
        data object Stop : RetryDecision
    }

    var isMicEnabled: Boolean = false
        private set

    var isRecognitionActive: Boolean = false
        private set

    var isSpeaking: Boolean = false
        private set

    var retryAttempt: Int = 0
        private set

    var activeToken: Long = 0L
        private set

    /**
     * Manually activates continuous listening. Always marks [StartDecision.showInitialPrompt] = true
     * so the user sees "Listening… say a command" once at activation.
     */
    fun activate(): StartDecision {
        isMicEnabled = true
        isSpeaking = false
        retryAttempt = 0
        activeToken++
        isRecognitionActive = true
        return StartDecision(token = activeToken, showInitialPrompt = true)
    }

    /**
     * Manually turns listening OFF, invalidating all pending tokens and stopping retries immediately.
     */
    fun turnOff() {
        isMicEnabled = false
        isRecognitionActive = false
        isSpeaking = false
        retryAttempt = 0
        activeToken++
    }

    fun isTokenCurrent(token: Long): Boolean = isMicEnabled && token == activeToken

    /**
     * Called when the recognizer confirms it is ready for speech; resets error backoff.
     */
    fun onSpeechReady(token: Long) {
        if (!isTokenCurrent(token)) return
        retryAttempt = 0
    }

    /**
     * Called when a final recognized command arrives. Invalidates the current recognition
     * token so duplicate callbacks cannot double-dispatch, and resets retry backoff.
     */
    fun onCommandResult(token: Long): Boolean {
        if (!isTokenCurrent(token) || !isRecognitionActive) return false
        isRecognitionActive = false
        retryAttempt = 0
        activeToken++
        return true
    }

    /**
     * Called before Pipo starts speaking TTS so recognition stops and Pipo never hears itself.
     */
    fun onTtsStarted() {
        isSpeaking = true
        isRecognitionActive = false
        activeToken++
    }

    /**
     * Called after Pipo finishes speaking TTS. If the mic is still ON, returns a silent
     * restart decision ([StartDecision.showInitialPrompt] = false).
     */
    fun onTtsFinished(): StartDecision? {
        isSpeaking = false
        if (!isMicEnabled) return null
        if (isRecognitionActive) return null
        activeToken++
        isRecognitionActive = true
        return StartDecision(token = activeToken, showInitialPrompt = false)
    }

    /**
     * Requests the next recognition cycle after a command finishes without TTS.
     * Never shows the initial "Listening…" prompt again and never creates duplicate sessions.
     */
    fun requestSilentRestart(): StartDecision? {
        if (!isMicEnabled || isSpeaking) return null
        if (isRecognitionActive) return null
        activeToken++
        isRecognitionActive = true
        return StartDecision(token = activeToken, showInitialPrompt = false)
    }

    /**
     * Computes adaptive retry backoff after a recoverable recognizer error.
     * Returns [RetryDecision.Stop] immediately if the mic was turned OFF or Pipo is speaking.
     */
    fun onRecoverableError(token: Long, isBusyOrAudioError: Boolean): RetryDecision {
        if (!isTokenCurrent(token) || isSpeaking) return RetryDecision.Stop
        isRecognitionActive = false
        val delayMs = computeRetryDelayMs(retryAttempt, isBusyOrAudioError)
        retryAttempt = min(retryAttempt + 1, MAX_RETRY_BACKOFF_INDEX)
        activeToken++
        return RetryDecision.RetryAfter(token = activeToken, delayMs = delayMs)
    }

    /**
     * Marks a retry timer as executing the actual recognizer start.
     */
    fun beginRetryExecution(token: Long): Boolean {
        if (!isMicEnabled || isSpeaking || token != activeToken || isRecognitionActive) return false
        isRecognitionActive = true
        return true
    }

    companion object {
        private const val MAX_RETRY_BACKOFF_INDEX = 3
        private val NORMAL_BACKOFF_MS = longArrayOf(500L, 900L, 1400L, 2000L)
        private val BUSY_BACKOFF_MS = longArrayOf(800L, 1300L, 1900L, 2500L)

        fun computeRetryDelayMs(attempt: Int, isBusyOrAudioError: Boolean): Long {
            val table = if (isBusyOrAudioError) BUSY_BACKOFF_MS else NORMAL_BACKOFF_MS
            val index = attempt.coerceIn(0, table.lastIndex)
            return table[index]
        }
    }
}
