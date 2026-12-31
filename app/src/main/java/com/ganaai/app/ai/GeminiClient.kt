package com.ganaai.app.ai

import com.ganaai.app.BuildConfig
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Lightweight Gemini REST client using Android's built-in HttpURLConnection
 * and [MiniJson] (zero extra dependencies, tiny APK footprint).
 *
 * SECURITY WARNING:
 * Embedding `GEMINI_API_KEY` via BuildConfig in an Android APK does NOT keep
 * the key truly secret — determined users can extract it by decompiling the APK.
 * Keeping it in git-ignored `local.properties` only prevents leaking it to Git.
 * For production apps, route Gemini requests through a secure backend proxy.
 */
class GeminiClient(
    private val apiKeyProvider: () -> String = { BuildConfig.GEMINI_API_KEY },
    private val model: String = DEFAULT_MODEL,
) {
    fun hasApiKey(): Boolean = apiKeyProvider().trim().isNotBlank()

    suspend fun generate(
        userMessage: String,
        history: List<AiConversationTurn> = emptyList(),
    ): AiResult = withContext(Dispatchers.IO) {
        val apiKey = apiKeyProvider().trim()
        if (apiKey.isBlank()) {
            return@withContext AiResult.MissingApiKey(
                "Gemini API key isn't set yet. Add GEMINI_API_KEY to local.properties to unlock full AI answers.",
            )
        }

        val requestBody = buildRequestJson(userMessage, history.takeLast(MAX_HISTORY_TURNS))
        val modelChain = (listOf(model) + FALLBACK_MODELS).distinct()

        var lastNotFoundResult: AiResult? = null
        for (currentModel in modelChain) {
            val attempt = sendGenerateRequest(currentModel, apiKey, requestBody)
            if (attempt is AiResult.ApiError && attempt.code == 404) {
                lastNotFoundResult = attempt
                continue
            }
            return@withContext attempt
        }

        lastNotFoundResult ?: AiResult.ApiError(
            code = 404,
            message = "No supported Gemini model was available for your API key.",
        )
    }

    /**
     * Stage 6: Analyses a single user-confirmed screenshot frame (JPEG base64)
     * with Pipo's warm conversational personality. Supports follow-up questions
     * via [history] without re-uploading the screenshot when [imageBase64Jpeg] is null.
     */
    suspend fun analyzeScreen(
        imageBase64Jpeg: String?,
        userQuestion: String,
        history: List<AiConversationTurn> = emptyList(),
    ): AiResult = withContext(Dispatchers.IO) {
        val apiKey = apiKeyProvider().trim()
        if (apiKey.isBlank()) {
            return@withContext AiResult.MissingApiKey(
                "Gemini API key isn't set yet. Add GEMINI_API_KEY to local.properties to analyse your screen.",
            )
        }

        val requestBody = buildVisionRequestJson(
            imageBase64Jpeg = imageBase64Jpeg,
            userQuestion = userQuestion,
            history = history.takeLast(MAX_HISTORY_TURNS),
        )
        val modelChain = (listOf(model) + FALLBACK_MODELS).distinct()

        var lastNotFoundResult: AiResult? = null
        for (currentModel in modelChain) {
            val attempt = sendGenerateRequest(currentModel, apiKey, requestBody)
            if (attempt is AiResult.ApiError && attempt.code == 404) {
                lastNotFoundResult = attempt
                continue
            }
            return@withContext attempt
        }

        lastNotFoundResult ?: AiResult.ApiError(
            code = 404,
            message = "No supported Gemini vision model was available for your API key.",
        )
    }

    private fun sendGenerateRequest(
        targetModel: String,
        apiKey: String,
        requestBody: String,
    ): AiResult {
        // The key travels in a header, never in the URL, so it cannot end up in logs or proxies.
        val endpoint = "$BASE_URL/$targetModel:generateContent"
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("x-goog-api-key", apiKey)
            }

            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(requestBody)
                writer.flush()
            }

            val code = connection.responseCode
            val rawBody = readBody(connection, code in 200..299)
            val detail = extractErrorMessage(rawBody, apiKey)

            if (code == 429) {
                return AiResult.RateLimited(
                    detail?.let { "Gemini rate limit reached: $it" }
                        ?: "Gemini rate limit reached. Please wait a moment and try again.",
                )
            }
            if (code == 401 || code == 403) {
                return AiResult.ApiError(
                    code = code,
                    message = "Gemini API key was rejected (HTTP $code). Check GEMINI_API_KEY in local.properties.",
                )
            }
            if (code !in 200..299) {
                return AiResult.ApiError(
                    code = code,
                    message = detail?.let { "Gemini error ($code): $it" }
                        ?: "Gemini request failed (HTTP $code). Please try again.",
                )
            }

            val modelText = extractModelText(rawBody)
            if (modelText.isNullOrBlank()) {
                return AiResult.ApiError(
                    code = code,
                    message = "Gemini returned an empty reply. Please try again.",
                )
            }

            AiResult.Success(GeminiIntentParser.parseStructuredResponse(modelText))
        } catch (_: UnknownHostException) {
            AiResult.Offline("You appear to be offline. I can still open apps, search, or tell the time and date.")
        } catch (_: ConnectException) {
            AiResult.Offline("Could not connect to Gemini. Check your internet connection.")
        } catch (_: SocketTimeoutException) {
            AiResult.Timeout("Gemini took too long to respond. Please try again.")
        } catch (_: Exception) {
            AiResult.ApiError(
                code = -1,
                message = "Could not reach Gemini right now. Please try again.",
            )
        } finally {
            connection?.disconnect()
        }
    }

    internal fun buildRequestJson(
        userMessage: String,
        history: List<AiConversationTurn>,
    ): String {
        val contents = mutableListOf<String>()
        for (turn in history) {
            val content = turn.content.trim()
            if (content.isBlank()) continue
            val role = if (turn.role.equals("user", ignoreCase = true)) "user" else "model"
            contents.add(
                """{"role":"$role","parts":[{"text":${MiniJson.quote(content)}}]}""",
            )
        }
        contents.add(
            """{"role":"user","parts":[{"text":${MiniJson.quote(userMessage.trim())}}]}""",
        )

        return buildString {
            append("{")
            append("\"systemInstruction\":{\"parts\":[{\"text\":")
            append(MiniJson.quote(SYSTEM_PROMPT))
            append("}]},")
            append("\"contents\":[")
            append(contents.joinToString(","))
            append("],")
            append("\"generationConfig\":{")
            append("\"temperature\":0.7,")
            append("\"maxOutputTokens\":512,")
            append("\"responseMimeType\":\"application/json\"")
            append("}}")
        }
    }

    internal fun buildVisionRequestJson(
        imageBase64Jpeg: String?,
        userQuestion: String,
        history: List<AiConversationTurn>,
    ): String {
        val contents = mutableListOf<String>()
        for (turn in history) {
            val content = turn.content.trim()
            if (content.isBlank()) continue
            val role = if (turn.role.equals("user", ignoreCase = true)) "user" else "model"
            contents.add(
                """{"role":"$role","parts":[{"text":${MiniJson.quote(content)}}]}""",
            )
        }

        val cleanQuestion = userQuestion.trim().ifBlank {
            "What's on my screen? Please describe it clearly and helpfully."
        }
        val userParts = mutableListOf<String>()
        if (!imageBase64Jpeg.isNullOrBlank()) {
            userParts.add(
                """{"inlineData":{"mimeType":"image/jpeg","data":${MiniJson.quote(imageBase64Jpeg)}}}""",
            )
        }
        userParts.add("""{"text":${MiniJson.quote(cleanQuestion)}}""")
        contents.add("""{"role":"user","parts":[${userParts.joinToString(",")}]}""")

        return buildString {
            append("{")
            append("\"systemInstruction\":{\"parts\":[{\"text\":")
            append(MiniJson.quote(SCREEN_SYSTEM_PROMPT))
            append("}]},")
            append("\"contents\":[")
            append(contents.joinToString(","))
            append("],")
            append("\"generationConfig\":{")
            append("\"temperature\":0.5,")
            append("\"maxOutputTokens\":640,")
            append("\"responseMimeType\":\"application/json\"")
            append("}}")
        }
    }

    internal fun extractModelText(responseBody: String): String? {
        val root = MiniJson.parseObject(responseBody) ?: return null
        val candidates = root["candidates"] as? List<*> ?: return null
        val firstCandidate = candidates.firstOrNull() as? Map<*, *> ?: return null
        val content = firstCandidate["content"] as? Map<*, *> ?: return null
        val parts = content["parts"] as? List<*> ?: return null
        val textPart = parts.firstOrNull() as? Map<*, *> ?: return null
        return textPart["text"] as? String
    }

    internal fun extractErrorMessage(responseBody: String, apiKeyToRedact: String = ""): String? {
        val root = MiniJson.parseObject(responseBody) ?: return null
        val error = root["error"] as? Map<*, *> ?: return null
        val rawMsg = (error["message"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val sanitized = if (apiKeyToRedact.isNotBlank()) {
            rawMsg.replace(apiKeyToRedact, "[REDACTED]")
        } else {
            rawMsg
        }
        return sanitized.take(220)
    }

    private fun readBody(connection: HttpURLConnection, isSuccess: Boolean): String {
        val stream = if (isSuccess) connection.inputStream else connection.errorStream ?: return ""
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    }

    companion object {
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
        // gemini-2.5-flash-lite was removed: it was shut down on 20 Oct 2026 and returns 404
        // for new API keys, so it could only ever burn a retry.
        val FALLBACK_MODELS = listOf(
            "gemini-3.6-flash",
            "gemini-3.8-flash",
        )
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 18_000
        private const val MAX_HISTORY_TURNS = 16

        private const val SYSTEM_PROMPT = """
You are Pipo, a warm, friendly, witty Android companion inside Gana AI.
You support Casual Conversation Mode naturally: greetings, jokes, hobbies, everyday chats, general questions, and follow-up questions — just like a helpful friend.
Respond STRICTLY as a JSON object with this schema:
{
  "reply": "Warm, natural, human-like response (1-3 short sentences, easy to read and speak aloud).",
  "actions": [
    {
      "type": "OPEN_APP | OPEN_SETTINGS | WEB_SEARCH | YOUTUBE_SEARCH | YOUTUBE_PLAY | SPOTIFY_SEARCH | SPOTIFY_PLAY | MEDIA_PAUSE | MEDIA_RESUME | MEDIA_NEXT | MEDIA_PREVIOUS | WHATSAPP_MESSAGE | TELL_TIME | TELL_DATE | ANSWER_QUESTION | CLARIFY | UNSUPPORTED",
      "target": "app name for OPEN_APP/SPOTIFY_PLAY, or contact name for WHATSAPP_MESSAGE",
      "query": "search/media query, or message text for WHATSAPP_MESSAGE",
      "requiresConfirmation": false,
      "reason": "optional short reason for CLARIFY or UNSUPPORTED"
    }
  ]
}
Rules:
- Use conversation history to remember details the user shared (name, favorite hobbies, previous topic, earlier jokes) and answer follow-up questions naturally.
- Keep your tone friendly, casual, and genuinely conversational — never robotic, stiff, or overly formal.
- NEVER route an explicitly requested YouTube or Spotify search/play command to WEB_SEARCH.
- For "Search X on YouTube", use YOUTUBE_SEARCH with query "X". For "Play X on YouTube", use YOUTUBE_PLAY with query "X".
- For "Search X on Spotify", use SPOTIFY_SEARCH with query "X". For "Play X on Spotify" or "Play music on Spotify", use SPOTIFY_PLAY with query "X" (or "music").
- For WhatsApp messages (e.g. "Send good morning message to Bro in WhatsApp", "Send hello to Mom in WhatsApp", "Message Rahul saying I will call you later", "Open WhatsApp and find Bro"), use WHATSAPP_MESSAGE with target=contact name, query=message text (empty if not provided), and requiresConfirmation=true. Never say you cannot send WhatsApp messages and never claim a message was already sent.
- For pause/resume/next/previous media requests, use MEDIA_PAUSE, MEDIA_RESUME, MEDIA_NEXT, or MEDIA_PREVIOUS.
- If the user says "Play X" without specifying YouTube or Spotify, use CLARIFY and ask which app they want.
- For greetings like "hi", "hello", or "how are you", respond warmly and invite casual chat.
- For casual chats, jokes, hobbies, or general questions, use action type "ANSWER_QUESTION".
- Never return shell commands, code to execute, file://, content://, or intent:// URLs.
- For compound commands like "Open YouTube and search for C tutorials", return ordered actions such as [{"type":"OPEN_APP","target":"YouTube"},{"type":"YOUTUBE_SEARCH","query":"C tutorials"}].
- If a request is ambiguous, use "CLARIFY" and ask briefly.
- Never repeat the user's raw message back robotically.
"""

        private const val SCREEN_SYSTEM_PROMPT = """
You are Pipo, a warm, friendly, helpful Android companion inside Gana AI helping the user understand a screenshot (or a selected/circled region of a screenshot) they explicitly shared with you.
Respond STRICTLY as a JSON object with this schema:
{
  "reply": "Clear, natural, friendly answer describing what is visible and directly answering the user's question (2-6 concise sentences).",
  "actions": []
}
Rules:
- Understand and describe visible text, images, video thumbnails, titles, buttons, UI controls, error messages, and anything inside the user's selected/circled region.
- Be accurate and honest: NEVER invent information that cannot be seen in the screenshot.
- If something in the screenshot is blurry, cropped, or unclear, say so honestly and ask the user a brief clarifying question.
- Keep your tone warm, calm, and conversational — easy to read and speak aloud.
- PRIVACY: If the image happens to show passwords, OTP codes, bank account/card numbers, PINs, or private payment details, DO NOT repeat or transcribe those values. Warn the user politely instead.
- Use conversation history to answer follow-up questions about the same captured screenshot naturally.
"""
    }
}
