package com.ganaai.app.ai

import java.util.Locale

/**
 * Parses and strictly validates structured JSON returned by Gemini.
 * - Rejects unknown action types, shell commands, arbitrary code, and unsafe URL schemes.
 * - Strips markdown code fences if a model wraps JSON in ```json ... ```.
 * - Falls back cleanly to a plain answer if JSON is malformed or missing action fields.
 */
object GeminiIntentParser {

    private const val MAX_ACTIONS_PER_TURN = 4

    private val ALLOWED_TYPES = AiActionType.entries.associateBy { it.name }

    private val BLOCKED_TARGET_PATTERNS = listOf(
        "shell", "cmd", "bash", "sh ", "su ", "rm ", "exec", "eval",
        "javascript:", "file://", "content://", "intent://",
    )

    fun parseStructuredResponse(rawModelText: String): AiResponse {
        val trimmed = rawModelText.trim()
        if (trimmed.isBlank()) {
            return AiResponse(
                displayText = "I didn't receive a response. Please try again.",
                spokenText = "I didn't receive a response. Please try again.",
                actions = listOf(AiAction(AiActionType.UNSUPPORTED)),
                errorMessage = "Empty model response",
            )
        }

        val jsonCandidate = stripCodeFences(trimmed)
        val obj = MiniJson.parseObject(jsonCandidate)
        if (obj == null) {
            // Safe plain-text fallback — never executes any actions if JSON didn't parse.
            val safeText = trimmed.take(900)
            return AiResponse(
                displayText = safeText,
                spokenText = safeText,
                actions = listOf(AiAction(AiActionType.ANSWER_QUESTION)),
            )
        }

        val replyRaw = (obj["reply"] as? String)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: (obj["answer"] as? String)?.trim().orEmpty()

        val rawActions = (obj["actions"] as? List<*>) ?: emptyList<Any?>()
        val validatedActions = mutableListOf<AiAction>()

        for (entry in rawActions) {
            if (validatedActions.size >= MAX_ACTIONS_PER_TURN) break
            val actionMap = entry as? Map<*, *> ?: continue
            val parsed = validateAction(actionMap) ?: continue
            validatedActions.add(parsed)
        }

        val finalActions = if (validatedActions.isEmpty()) {
            listOf(AiAction(AiActionType.ANSWER_QUESTION))
        } else {
            validatedActions
        }

        val display = if (replyRaw.isNotBlank()) {
            replyRaw
        } else {
            buildDefaultReply(finalActions)
        }

        return AiResponse(
            displayText = display,
            spokenText = display,
            actions = finalActions,
        )
    }

    private fun validateAction(map: Map<*, *>): AiAction? {
        val rawType = (map["type"] as? String)
            ?.trim()
            ?.uppercase(Locale.ROOT)
            ?.replace('-', '_')
            ?.replace(' ', '_')
            ?: return null

        val type = ALLOWED_TYPES[rawType] ?: return AiAction(
            type = AiActionType.UNSUPPORTED,
            reason = "Unsupported or disallowed action type: $rawType",
        )

        val target = ((map["target"] as? String) ?: "").trim().take(120)
        val query = ((map["query"] as? String) ?: "").trim().take(240)
        val reason = ((map["reason"] as? String) ?: "").trim().take(200)
        val modelFlaggedConfirm = (map["requiresConfirmation"] as? Boolean) ?: false

        // Reject shell/code/unsafe URI schemes in targets or queries
        if (containsBlockedPattern(target) || containsBlockedPattern(query)) {
            return AiAction(
                type = AiActionType.UNSUPPORTED,
                reason = "Blocked unsafe action target or query.",
            )
        }

        // Validate required fields per allowlisted action type
        return when (type) {
            AiActionType.OPEN_APP -> {
                if (target.isBlank()) return AiAction(AiActionType.CLARIFY, reason = "Missing app name.")
                AiAction(
                    type = type,
                    target = target,
                    query = query,
                    requiresConfirmation = modelFlaggedConfirm,
                    reason = reason,
                )
            }
            AiActionType.WEB_SEARCH,
            AiActionType.YOUTUBE_SEARCH,
            AiActionType.YOUTUBE_PLAY,
            AiActionType.SPOTIFY_SEARCH,
            -> {
                val effectiveQuery = query.ifBlank { target }
                if (effectiveQuery.isBlank()) return AiAction(AiActionType.CLARIFY, reason = "Missing search query.")
                AiAction(
                    type = type,
                    target = target,
                    query = effectiveQuery,
                    requiresConfirmation = modelFlaggedConfirm,
                    reason = reason,
                )
            }
            AiActionType.SPOTIFY_PLAY -> {
                val effectiveQuery = query.ifBlank { "music" }
                AiAction(
                    type = type,
                    target = target.ifBlank { "Spotify" },
                    query = effectiveQuery,
                    requiresConfirmation = modelFlaggedConfirm,
                    reason = reason,
                )
            }
            AiActionType.WHATSAPP_MESSAGE -> {
                if (target.isBlank()) return AiAction(AiActionType.CLARIFY, reason = "Missing contact name for WhatsApp.")
                AiAction(
                    type = type,
                    target = target,
                    query = query,
                    requiresConfirmation = true,
                    reason = reason,
                )
            }
            AiActionType.MEDIA_PAUSE,
            AiActionType.MEDIA_RESUME,
            AiActionType.MEDIA_NEXT,
            AiActionType.MEDIA_PREVIOUS,
            AiActionType.OPEN_SETTINGS,
            AiActionType.TELL_TIME,
            AiActionType.TELL_DATE,
            AiActionType.ANSWER_QUESTION,
            AiActionType.CLARIFY,
            AiActionType.UNSUPPORTED,
            -> AiAction(
                type = type,
                target = target,
                query = query,
                requiresConfirmation = modelFlaggedConfirm,
                reason = reason,
            )
        }
    }

    private fun containsBlockedPattern(value: String): Boolean {
        if (value.isBlank()) return false
        val lower = value.lowercase(Locale.ROOT)
        return BLOCKED_TARGET_PATTERNS.any { lower.contains(it) }
    }

    private fun stripCodeFences(text: String): String {
        val trimmed = text.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val firstNewline = trimmed.indexOf('\n')
        val withoutStart = if (firstNewline >= 0) trimmed.substring(firstNewline + 1) else trimmed.removePrefix("```")
        val endFence = withoutStart.lastIndexOf("```")
        return if (endFence >= 0) withoutStart.substring(0, endFence).trim() else withoutStart.trim()
    }

    private fun buildDefaultReply(actions: List<AiAction>): String {
        val first = actions.firstOrNull() ?: return "Done."
        return when (first.type) {
            AiActionType.OPEN_APP -> "Opening ${first.target}."
            AiActionType.OPEN_SETTINGS -> "Opening Settings."
            AiActionType.YOUTUBE_SEARCH -> "Searching YouTube for ${first.query}."
            AiActionType.YOUTUBE_PLAY -> "Opening YouTube for ${first.query}."
            AiActionType.SPOTIFY_SEARCH -> "Searching Spotify for ${first.query}."
            AiActionType.SPOTIFY_PLAY -> "Opening Spotify for ${first.query}."
            AiActionType.WHATSAPP_MESSAGE -> if (first.query.isNotBlank()) {
                "Should I send '${first.query}' to ${first.target} on WhatsApp?"
            } else {
                "What should I send to ${first.target} on WhatsApp?"
            }
            AiActionType.MEDIA_PAUSE -> "Sending pause command."
            AiActionType.MEDIA_RESUME -> "Sending resume command."
            AiActionType.MEDIA_NEXT -> "Skipping to the next track."
            AiActionType.MEDIA_PREVIOUS -> "Going back to the previous track."
            AiActionType.WEB_SEARCH -> "Searching Google for ${first.query}."
            AiActionType.TELL_TIME -> "Checking the current time."
            AiActionType.TELL_DATE -> "Checking today's date."
            AiActionType.CLARIFY -> first.reason.ifBlank { "Could you clarify what you'd like me to do?" }
            AiActionType.UNSUPPORTED -> first.reason.ifBlank { "I can't do that action safely yet." }
            AiActionType.ANSWER_QUESTION -> "Here you go."
        }
    }
}
