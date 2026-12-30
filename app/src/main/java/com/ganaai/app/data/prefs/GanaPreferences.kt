package com.ganaai.app.data.prefs

/**
 * Persisted user preferences for Gana AI (Voice + Pipo appearance).
 * Intentionally excludes any API key field; Gemini key comes from local.properties.
 */
data class GanaPreferences(
    val voiceMuted: Boolean = false,
    val autoPlayVoice: Boolean = true,
    val voiceSpeechRate: Float = 1.02f,
    val voicePitch: Float = 1.22f,
    val pipoIdleAnimationEnabled: Boolean = true,
    val pipoFloatingSizeDp: Float = 92f,
    val pipoSnapToEdge: Boolean = true,
    val screenUseText: Boolean = true,
    val screenUseScreenshot: Boolean = true,
)
