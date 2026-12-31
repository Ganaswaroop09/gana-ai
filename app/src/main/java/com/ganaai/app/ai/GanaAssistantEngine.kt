package com.ganaai.app.ai

import com.ganaai.app.actions.VoiceCommand
import com.ganaai.app.actions.VoiceCommandParser

/**
 * Coordinates fast local command parsing with Gemini natural-language understanding.
 *
 * Strategy:
 * 1. Instant local execution for well-known deterministic commands (time, date, settings,
 *    open app, web/YouTube search, and compound "open X and search for Y").
 * 2. Gemini AI for general questions, explanations, natural-language requests, and
 *    follow-up conversation context.
 * 3. Graceful offline / missing-key / rate-limit fallback messages so Pipo never crashes.
 */
class GanaAssistantEngine(
    private val geminiClient: GeminiClient = GeminiClient(),
) {
    fun hasApiKey(): Boolean = geminiClient.hasApiKey()

    suspend fun process(
        userText: String,
        history: List<AiConversationTurn> = emptyList(),
        isFollowUp: Boolean = false,
        isChatMode: Boolean = false,
    ): AiResponse {
        val trimmed = userText.trim()
        if (trimmed.isBlank()) {
            return AiResponse(
                displayText = "I didn't catch that. Please try again.",
                spokenText = "I didn't catch that. Please try again.",
                actions = listOf(AiAction(AiActionType.CLARIFY, reason = "Empty input")),
                isOfflineFallback = true,
            )
        }

        // Fast local path for direct device commands & deterministic compound commands
        val localCmd = VoiceCommandParser.parse(trimmed, isFollowUp = isFollowUp)
        val shouldSkipLocal = isChatMode &&
            (localCmd is VoiceCommand.ConfirmYes || localCmd is VoiceCommand.ConfirmNo)
        if (localCmd !is VoiceCommand.Unsupported && !shouldSkipLocal) {
            return commandToAiResponse(localCmd)
        }

        // Natural-language questions / complex instructions -> Gemini AI
        return when (val result = geminiClient.generate(trimmed, history)) {
            is AiResult.Success -> result.response
            is AiResult.MissingApiKey -> AiResponse(
                displayText = result.message,
                spokenText = "Gemini API key is not configured yet. I can still open apps, search the web, or tell the time and date.",
                actions = listOf(AiAction(AiActionType.UNSUPPORTED, reason = "Missing API key")),
                isOfflineFallback = true,
                errorMessage = result.message,
            )
            is AiResult.Offline -> AiResponse(
                displayText = result.message,
                spokenText = result.message,
                actions = listOf(AiAction(AiActionType.UNSUPPORTED, reason = "Offline")),
                isOfflineFallback = true,
                errorMessage = result.message,
            )
            is AiResult.RateLimited -> AiResponse(
                displayText = result.message,
                spokenText = result.message,
                actions = listOf(AiAction(AiActionType.UNSUPPORTED, reason = "Rate limited")),
                isOfflineFallback = true,
                errorMessage = result.message,
            )
            is AiResult.Timeout -> AiResponse(
                displayText = result.message,
                spokenText = result.message,
                actions = listOf(AiAction(AiActionType.UNSUPPORTED, reason = "Timeout")),
                isOfflineFallback = true,
                errorMessage = result.message,
            )
            is AiResult.ApiError -> AiResponse(
                displayText = result.message,
                spokenText = result.message,
                actions = listOf(AiAction(AiActionType.UNSUPPORTED, reason = "API error ${result.code}")),
                isOfflineFallback = true,
                errorMessage = result.message,
            )
        }
    }

    internal fun commandToAiResponse(command: VoiceCommand): AiResponse {
        val actions = flattenCommandActions(command)
        val reply = when (command) {
            VoiceCommand.OpenSettings -> "Opening Settings."
            VoiceCommand.TellTime -> "Checking the time."
            VoiceCommand.TellDate -> "Checking today's date."
            is VoiceCommand.OpenApp -> "Opening ${command.appQuery}."
            is VoiceCommand.CloseApp -> "Closing ${command.appQuery}."
            is VoiceCommand.SendWhatsAppMessage -> "Preparing a WhatsApp message for ${command.contactQuery}."
            is VoiceCommand.CallContact -> "Looking up ${command.contactQuery} in your contacts."
            is VoiceCommand.SearchYouTube -> "Searching YouTube for ${command.query}."
            is VoiceCommand.PlayYouTube -> "Opening YouTube for ${command.query}."
            is VoiceCommand.SearchSpotify -> "Searching Spotify for ${command.query}."
            is VoiceCommand.PlaySpotify -> "Opening Spotify for ${command.query}."
            VoiceCommand.MediaPause -> "Sending pause command."
            VoiceCommand.MediaResume -> "Sending resume command."
            VoiceCommand.MediaNext -> "Skipping to the next track."
            VoiceCommand.MediaPrevious -> "Going back to the previous track."
            is VoiceCommand.SearchInActiveApp -> when {
                command.targetPackage == null ->
                    "I couldn't detect which app is open right now. Say \"Search ${command.query} on Google\" for a web search."
                command.targetPackage.equals("com.google.android.youtube", ignoreCase = true) ->
                    "Searching YouTube for ${command.query}."
                else ->
                    "Searching inside the open app for ${command.query}."
            }
            is VoiceCommand.SearchWeb -> "Searching Google for ${command.query}."
            VoiceCommand.ScrollDown -> "Scrolling down."
            VoiceCommand.ScrollUp -> "Scrolling up."
            is VoiceCommand.ClickText -> "Tapping ${command.text}."
            is VoiceCommand.Compound -> "Done, running your steps."
            VoiceCommand.ConfirmYes -> "Sure, I'm listening."
            VoiceCommand.ConfirmNo -> "Okay, going to standby."
            VoiceCommand.PowerOff -> "Turning Pipo off."
            is VoiceCommand.Unsupported -> "I'm not sure how to do that yet."
        }
        return AiResponse(
            displayText = reply,
            spokenText = reply,
            actions = actions,
            isOfflineFallback = true,
        )
    }

    private fun flattenCommandActions(command: VoiceCommand): List<AiAction> = when (command) {
        VoiceCommand.OpenSettings -> listOf(AiAction(AiActionType.OPEN_SETTINGS))
        VoiceCommand.TellTime -> listOf(AiAction(AiActionType.TELL_TIME))
        VoiceCommand.TellDate -> listOf(AiAction(AiActionType.TELL_DATE))
        is VoiceCommand.OpenApp -> listOf(AiAction(AiActionType.OPEN_APP, target = command.appQuery))
        is VoiceCommand.SearchYouTube -> listOf(AiAction(AiActionType.YOUTUBE_SEARCH, query = command.query))
        is VoiceCommand.PlayYouTube -> listOf(AiAction(AiActionType.YOUTUBE_PLAY, target = "YouTube", query = command.query))
        is VoiceCommand.SearchSpotify -> listOf(AiAction(AiActionType.SPOTIFY_SEARCH, target = "Spotify", query = command.query))
        is VoiceCommand.PlaySpotify -> listOf(AiAction(AiActionType.SPOTIFY_PLAY, target = "Spotify", query = command.query))
        VoiceCommand.MediaPause -> listOf(AiAction(AiActionType.MEDIA_PAUSE))
        VoiceCommand.MediaResume -> listOf(AiAction(AiActionType.MEDIA_RESUME))
        VoiceCommand.MediaNext -> listOf(AiAction(AiActionType.MEDIA_NEXT))
        VoiceCommand.MediaPrevious -> listOf(AiAction(AiActionType.MEDIA_PREVIOUS))
        VoiceCommand.ScrollDown, VoiceCommand.ScrollUp, is VoiceCommand.ClickText -> emptyList()
        is VoiceCommand.SearchInActiveApp -> {
            if (command.targetPackage.equals("com.google.android.youtube", ignoreCase = true)) {
                listOf(AiAction(AiActionType.YOUTUBE_SEARCH, query = command.query))
            } else {
                emptyList()
            }
        }
        is VoiceCommand.SearchWeb -> listOf(AiAction(AiActionType.WEB_SEARCH, query = command.query))
        is VoiceCommand.SendWhatsAppMessage -> listOf(
            AiAction(
                type = AiActionType.WHATSAPP_MESSAGE,
                target = command.contactQuery,
                query = command.message.orEmpty(),
                requiresConfirmation = true,
            ),
        )
        is VoiceCommand.Compound -> command.steps.flatMap { flattenCommandActions(it) }
        VoiceCommand.ConfirmYes,
        VoiceCommand.ConfirmNo,
        VoiceCommand.PowerOff,
        is VoiceCommand.CloseApp,
        is VoiceCommand.CallContact,
        is VoiceCommand.Unsupported,
        -> emptyList()
    }
}
