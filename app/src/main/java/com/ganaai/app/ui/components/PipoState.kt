package com.ganaai.app.ui.components

/**
 * The four animation states for Pipo on the Gana AI home screen.
 * Pipo remains standing on his blue eggshell across all states.
 */
enum class PipoState {
    /** Standing, natural irregular blinks, occasional left/right glances, subtle breathing. */
    IDLE,

    /** Standing, attentive gaze toward the user with a slight head tilt when mic is active. */
    LISTENING,

    /** Standing, glances upward with a slight tilt and pauses briefly before replying. */
    THINKING,

    /** Standing, moves beak in time with spoken reply, subtle head movements and blinks. */
    SPEAKING,
}
