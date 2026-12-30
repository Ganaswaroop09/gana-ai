package com.ganaai.app.screen

/**
 * Pure-JVM state machine guarding the Ask About Screen capture & transition flow:
 * - Prevents duplicate MediaProjection capture requests.
 * - Preserves the user's drawn region across Android's system consent dialog.
 * - Transitions cleanly from SELECTING -> CAPTURING -> PROMPT_BAR after 1 frame.
 * - Handles permission cancellation gracefully back to SELECTING.
 */
enum class AskOverlayStage {
    SELECTING,
    CAPTURING,
    PROMPT_BAR,
}

data class PendingSelection(
    val region: NormalizedRegion,
    val isCircle: Boolean,
)

class ScreenSelectionHandoff {
    var stage: AskOverlayStage = AskOverlayStage.SELECTING
        private set

    var pendingSelection: PendingSelection? = null
        private set

    var isConsentDialogOpen: Boolean = false
        private set

    var isCaptureInFlight: Boolean = false
        private set

    /**
     * Returns true if a new MediaProjection consent dialog may be launched.
     * Blocks duplicate requests while consent or capture is already in progress.
     */
    fun beginConsentRequest(region: NormalizedRegion?, isCircle: Boolean): Boolean {
        if (isConsentDialogOpen || isCaptureInFlight) return false
        pendingSelection = region?.let { PendingSelection(it, isCircle) }
        isConsentDialogOpen = true
        return true
    }

    /**
     * Called when the user taps "Start" in Android's official consent dialog.
     */
    fun onConsentApproved(): Boolean {
        if (!isConsentDialogOpen && isCaptureInFlight) return false
        isConsentDialogOpen = false
        isCaptureInFlight = true
        stage = AskOverlayStage.CAPTURING
        return true
    }

    /**
     * Called when the user cancels Android's consent dialog.
     */
    fun onConsentCanceled() {
        isConsentDialogOpen = false
        isCaptureInFlight = false
        pendingSelection = null
        stage = AskOverlayStage.SELECTING
    }

    /**
     * Called after the single frame is captured and MediaProjection is released.
     * Returns the previously selected region (if any) and transitions to PROMPT_BAR.
     */
    fun onSingleFrameCaptured(): PendingSelection? {
        isConsentDialogOpen = false
        isCaptureInFlight = false
        val selection = pendingSelection
        pendingSelection = null
        stage = if (selection != null) AskOverlayStage.PROMPT_BAR else AskOverlayStage.SELECTING
        return selection
    }

    /**
     * Called when capture fails (e.g., FLAG_SECURE, timeout, service error).
     */
    fun onCaptureFailed() {
        isConsentDialogOpen = false
        isCaptureInFlight = false
        pendingSelection = null
        stage = AskOverlayStage.SELECTING
    }

    /**
     * Called when the user taps "Select again" from the prompt bar.
     */
    fun returnToSelection() {
        isConsentDialogOpen = false
        isCaptureInFlight = false
        pendingSelection = null
        stage = AskOverlayStage.SELECTING
    }
}
