package com.ganaai.app.ai

/**
 * Strictly allowlisted action types that Gana AI can execute.
 * Arbitrary code execution, shell commands, and unrestricted system operations
 * are never allowed.
 */
enum class AiActionType {
    OPEN_APP,
    OPEN_SETTINGS,
    WEB_SEARCH,
    YOUTUBE_SEARCH,
    YOUTUBE_PLAY,
    SPOTIFY_SEARCH,
    SPOTIFY_PLAY,
    MEDIA_PAUSE,
    MEDIA_RESUME,
    MEDIA_NEXT,
    MEDIA_PREVIOUS,
    WHATSAPP_MESSAGE,
    TELL_TIME,
    TELL_DATE,
    ANSWER_QUESTION,
    CLARIFY,
    UNSUPPORTED,
}

/**
 * Single validated action inside a structured AI response.
 */
data class AiAction(
    val type: AiActionType,
    val target: String = "",
    val query: String = "",
    val requiresConfirmation: Boolean = false,
    val reason: String = "",
)

/**
 * Structured response produced by Gemini (or offline local fallback).
 * [displayText] and [spokenText] stay aligned so written and spoken answers match.
 */
data class AiResponse(
    val displayText: String,
    val spokenText: String = displayText,
    val actions: List<AiAction> = emptyList(),
    val isOfflineFallback: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * Minimal conversation turn sent as context for follow-up questions.
 */
data class AiConversationTurn(
    val role: String, // "user" or "assistant"
    val content: String,
)

/**
 * Result wrapper for Gemini network requests.
 */
sealed interface AiResult {
    data class Success(val response: AiResponse) : AiResult
    data class MissingApiKey(val message: String) : AiResult
    data class Offline(val message: String) : AiResult
    data class RateLimited(val message: String) : AiResult
    data class Timeout(val message: String) : AiResult
    data class ApiError(val code: Int, val message: String) : AiResult
}
