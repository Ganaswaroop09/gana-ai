package com.ganaai.app.actions

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent

enum class MediaControlCommand(val keyCode: Int, val label: String) {
    PAUSE(KeyEvent.KEYCODE_MEDIA_PAUSE, "pause"),
    RESUME(KeyEvent.KEYCODE_MEDIA_PLAY, "resume"),
    NEXT(KeyEvent.KEYCODE_MEDIA_NEXT, "skip to the next track"),
    PREVIOUS(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "go back to the previous track"),
}

/**
 * Dispatches standard Android media transport commands to the active MediaSession
 * via [AudioManager.dispatchMediaKeyEvent] — no intrusive NotificationListenerService
 * permission required.
 *
 * Honesty note:
 * Because Android only allows reading third-party session playback states through a
 * user-authorized NotificationListenerService, this controller checks [AudioManager.isMusicActive]
 * where appropriate and reports transparently when it cannot guarantee a player responded.
 */
class MediaPlaybackController(private val context: Context) {

    fun sendCommand(command: MediaControlCommand): ActionResult {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return ActionResult(
                succeeded = false,
                replyText = "Audio controls aren't available on this device right now.",
            )

        val wasMusicActive = try {
            audioManager.isMusicActive
        } catch (_: Exception) {
            false
        }

        if (command == MediaControlCommand.PAUSE && !wasMusicActive) {
            return ActionResult(
                succeeded = false,
                replyText = "No active audio playback was detected to pause.",
            )
        }

        return try {
            val eventTime = SystemClock.uptimeMillis()
            val downEvent = KeyEvent(eventTime, eventTime, KeyEvent.ACTION_DOWN, command.keyCode, 0)
            val upEvent = KeyEvent(eventTime, eventTime, KeyEvent.ACTION_UP, command.keyCode, 0)
            audioManager.dispatchMediaKeyEvent(downEvent)
            audioManager.dispatchMediaKeyEvent(upEvent)

            Log.d("GanaMediaControl", "Dispatched ${command.name} (musicActiveBefore=$wasMusicActive)")
            val reply = when (command) {
                MediaControlCommand.PAUSE -> "Sent pause command to your active media player."
                MediaControlCommand.RESUME -> if (wasMusicActive) {
                    "Sent resume command to your active media player."
                } else {
                    "Sent resume command. If nothing starts, open your media app first."
                }
                MediaControlCommand.NEXT -> "Sent next-track command to your active media player."
                MediaControlCommand.PREVIOUS -> "Sent previous-track command to your active media player."
            }
            ActionResult(
                succeeded = true,
                replyText = reply,
                actionSummary = "MEDIA_${command.name}",
            )
        } catch (e: Exception) {
            Log.w("GanaMediaControl", "Media key dispatch failed for ${command.name}: ${e.javaClass.simpleName}")
            ActionResult(
                succeeded = false,
                replyText = "I couldn't send the ${command.label} command right now.",
            )
        }
    }
}
