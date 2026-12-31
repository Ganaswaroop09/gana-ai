package com.ganaai.app.voice

import android.util.Base64
import com.ganaai.app.BuildConfig
import com.ganaai.app.ai.MiniJson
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
 * Result wrapper for Gemini TTS audio synthesis.
 */
sealed interface GeminiTtsResult {
    data class Success(val audioBytes: ByteArray, val mimeType: String) : GeminiTtsResult
    data class MissingApiKey(val message: String) : GeminiTtsResult
    data class Offline(val message: String) : GeminiTtsResult
    data class RateLimited(val message: String) : GeminiTtsResult
    data class Timeout(val message: String) : GeminiTtsResult
    data class ApiError(val code: Int, val message: String) : GeminiTtsResult
}

/**
 * Dedicated client for Google's Gemini 3.8 Text-to-Speech API.
 * Strictly separated from the chat model (`gemini-3.5-flash-lite` in `GeminiClient`).
 *
 * Verified live default voice:
 * - Model: `gemini-3.8-flash-lite-tts` (cost-efficient, low latency)
 * - Voice: `en-in-assistant-10` (Digital Assistant 10, male, Indian English `en-IN`,
 *   "37-year-old Friend from India. Tone is reflective, calm, and reassuring.")
 *
 * SECURITY WARNING:
 * BuildConfig keys embedded inside an Android APK can be extracted via decompilation.
 * For production apps, proxy Gemini TTS requests through a secure backend service.
 */
class GeminiTtsClient(
    private val apiKeyProvider: () -> String = { BuildConfig.GEMINI_API_KEY },
    private val model: String = DEFAULT_TTS_MODEL,
    private val voiceId: String = DEFAULT_VOICE_ID,
    private val languageCode: String = DEFAULT_LANGUAGE_CODE,
    private val style: String = DEFAULT_STYLE,
) {
    fun hasApiKey(): Boolean = apiKeyProvider().trim().isNotBlank()

    suspend fun synthesize(text: String): GeminiTtsResult = withContext(Dispatchers.IO) {
        val cleanText = cleanForSpeech(text)
        if (cleanText.isBlank()) {
            return@withContext GeminiTtsResult.ApiError(400, "Nothing to speak.")
        }

        val apiKey = apiKeyProvider().trim()
        if (apiKey.isBlank()) {
            return@withContext GeminiTtsResult.MissingApiKey(
                "Gemini API key isn't configured in local.properties.",
            )
        }

        val requestBody = buildRequestJson(
            text = cleanText,
            voiceId = voiceId,
            languageCode = languageCode,
            style = style,
        )

        val modelChain = (listOf(model) + FALLBACK_TTS_MODELS).distinct()
        var lastNotFound: GeminiTtsResult? = null
        for (currentModel in modelChain) {
            val attempt = sendTtsRequest(currentModel, apiKey, requestBody)
            if (attempt is GeminiTtsResult.ApiError && attempt.code == 404) {
                lastNotFound = attempt
                continue
            }
            return@withContext attempt
        }

        lastNotFound ?: GeminiTtsResult.ApiError(
            code = 404,
            message = "No supported Gemini TTS model is available for your API key.",
        )
    }

    private fun sendTtsRequest(
        targetModel: String,
        apiKey: String,
        requestBody: String,
    ): GeminiTtsResult {
        // Header auth, not ?key=, so the key never appears in a URL.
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
                return GeminiTtsResult.RateLimited(
                    detail?.let { "Voice limit reached: $it" }
                        ?: "Voice rate limit reached. Please try again in a moment.",
                )
            }
            if (code == 401 || code == 403) {
                return GeminiTtsResult.ApiError(
                    code = code,
                    message = "Gemini API key was rejected (HTTP $code).",
                )
            }
            if (code !in 200..299) {
                return GeminiTtsResult.ApiError(
                    code = code,
                    message = detail?.let { "Voice error ($code): $it" }
                        ?: "Could not generate speech (HTTP $code).",
                )
            }

            val extracted = extractAudioBase64(rawBody)
                ?: return GeminiTtsResult.ApiError(
                    code = code,
                    message = "No audio data returned by Gemini TTS.",
                )

            val audioBytes = Base64.decode(extracted.second, Base64.DEFAULT)
            if (audioBytes.isEmpty()) {
                return GeminiTtsResult.ApiError(code = code, message = "Generated audio was empty.")
            }

            GeminiTtsResult.Success(audioBytes = audioBytes, mimeType = extracted.first)
        } catch (_: UnknownHostException) {
            GeminiTtsResult.Offline("You're offline. Text chat still works without voice.")
        } catch (_: ConnectException) {
            GeminiTtsResult.Offline("Could not connect to Gemini TTS.")
        } catch (_: SocketTimeoutException) {
            GeminiTtsResult.Timeout("Voice generation timed out. Please try again.")
        } catch (_: Exception) {
            GeminiTtsResult.ApiError(-1, "Could not generate voice audio right now.")
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Strictly follows Gemini 3.8 TTS schema:
     * - Style goes inside `parts[0].speechMetadata.style` (never in `text`).
     * - No `temperature`, `topP`, `topK`, `candidateCount`, or `systemInstruction`.
     * - Unary response defaults to complete WAV (`audio/wav`, 24 kHz, 16-bit mono PCM).
     */
    internal fun buildRequestJson(
        text: String,
        voiceId: String = DEFAULT_VOICE_ID,
        languageCode: String = DEFAULT_LANGUAGE_CODE,
        style: String = DEFAULT_STYLE,
    ): String {
        return buildString {
            append("{")
            append("\"contents\":[{\"parts\":[{")
            append("\"text\":")
            append(MiniJson.quote(text))
            if (style.isNotBlank()) {
                append(",\"speechMetadata\":{\"style\":")
                append(MiniJson.quote(style))
                append("}")
            }
            append("}]}],")
            append("\"generationConfig\":{")
            append("\"responseModalities\":[\"AUDIO\"],")
            append("\"speechConfig\":{")
            append("\"languageCode\":")
            append(MiniJson.quote(languageCode))
            append(",\"voiceConfig\":{\"voice\":")
            append(MiniJson.quote(voiceId))
            append("}}")
            append("}}")
        }
    }

    internal fun extractAudioBase64(responseBody: String): Pair<String, String>? {
        val root = MiniJson.parseObject(responseBody) ?: return null
        val candidates = root["candidates"] as? List<*> ?: return null
        val first = candidates.firstOrNull() as? Map<*, *> ?: return null
        val content = first["content"] as? Map<*, *> ?: return null
        val parts = content["parts"] as? List<*> ?: return null
        for (part in parts) {
            val partMap = part as? Map<*, *> ?: continue
            val inline = (partMap["inlineData"] ?: partMap["inline_data"]) as? Map<*, *> ?: continue
            val data = inline["data"] as? String
            val mime = (inline["mimeType"] ?: inline["mime_type"]) as? String ?: "audio/wav"
            if (!data.isNullOrBlank()) {
                return mime to data
            }
        }
        return null
    }

    private fun extractErrorMessage(responseBody: String, apiKeyToRedact: String): String? {
        val root = MiniJson.parseObject(responseBody) ?: return null
        val error = root["error"] as? Map<*, *> ?: return null
        val raw = (error["message"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return raw.replace(apiKeyToRedact, "[REDACTED]").take(180)
    }

    private fun readBody(connection: HttpURLConnection, isSuccess: Boolean): String {
        val stream = if (isSuccess) connection.inputStream else connection.errorStream ?: return ""
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    }

    internal fun cleanForSpeech(raw: String): String {
        return raw
            .replace(Regex("```[\\s\\S]*?```"), " ")
            .replace(Regex("[*_`#]+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(MAX_TTS_CHARS)
    }

    companion object {
        const val DEFAULT_TTS_MODEL = "gemini-3.8-flash-lite-tts"
        val FALLBACK_TTS_MODELS = listOf("gemini-3.8-flash-tts")
        const val DEFAULT_VOICE_ID = "en-in-assistant-10"
        const val DEFAULT_LANGUAGE_CODE = "en-IN"
        const val DEFAULT_STYLE = "friendly, calm, warm, welcoming conversational pace"
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 35_000
        private const val MAX_TTS_CHARS = 1800
    }
}
