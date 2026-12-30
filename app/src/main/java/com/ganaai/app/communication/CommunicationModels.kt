package com.ganaai.app.communication

import java.net.URLEncoder
import java.util.Locale

data class ContactMatch(
    val displayName: String,
    val phoneNumber: String,
    val normalizedDigits: String,
)

sealed interface CommunicationFlowState {
    data object Idle : CommunicationFlowState
    data class AwaitingContactChoice(
        val isWhatsApp: Boolean,
        val candidates: List<ContactMatch>,
        val pendingMessage: String? = null,
    ) : CommunicationFlowState

    data class AwaitingWhatsAppMessage(
        val contact: ContactMatch,
    ) : CommunicationFlowState

    data class AwaitingWhatsAppConfirm(
        val contact: ContactMatch,
        val message: String,
    ) : CommunicationFlowState

    data class AwaitingCallConfirm(
        val contact: ContactMatch,
    ) : CommunicationFlowState
}

sealed interface CommunicationStep {
    data class Ask(val promptText: String) : CommunicationStep
    data class ExecuteWhatsApp(val contact: ContactMatch, val message: String) : CommunicationStep
    data class ExecuteCall(val contact: ContactMatch) : CommunicationStep
    data class Canceled(val replyText: String) : CommunicationStep
    data object NotHandled : CommunicationStep
}

/**
 * Pure-JVM helpers for phone normalization, WhatsApp Click to Chat URL encoding,
 * and spoken disambiguation among duplicate contacts.
 */
object CommunicationHelpers {

    fun digitsOnly(raw: String): String = raw.filter { it.isDigit() }

    /**
     * Validates that a phone number contains 7 to 15 digits.
     */
    fun isValidPhoneNumber(raw: String): Boolean {
        val digits = digitsOnly(raw)
        return digits.length in 7..15
    }

    /**
     * Formats phone digits for WhatsApp Click to Chat (`api.whatsapp.com/send`).
     * Preserves international numbers as-is; prefixes 10-digit Indian mobile numbers
     * with country code `91` when no leading country code is present.
     */
    fun toWhatsAppDigits(raw: String, defaultCountryCode: String = "91"): String {
        val trimmed = raw.trim()
        val digits = digitsOnly(trimmed)
        if (digits.isBlank()) return ""
        if (trimmed.startsWith("+")) return digits
        if (digits.startsWith("00") && digits.length > 10) return digits.removePrefix("00")
        if (digits.length == 10) return defaultCountryCode + digits
        if (digits.length == 11 && digits.startsWith("0")) return defaultCountryCode + digits.drop(1)
        return digits
    }

    /**
     * Formats a clean `tel:` URI number preserving leading `+` for international dialing.
     */
    fun toTelUriNumber(raw: String): String {
        val trimmed = raw.trim()
        val digits = digitsOnly(trimmed)
        return if (trimmed.startsWith("+")) "+$digits" else digits
    }

    /**
     * Builds the official WhatsApp Click to Chat URL with properly URL-encoded text.
     * The user always taps Send manually inside WhatsApp.
     */
    fun buildWhatsAppClickToChatUrl(
        phoneNumber: String,
        message: String,
        defaultCountryCode: String = "91",
    ): String {
        val waDigits = toWhatsAppDigits(phoneNumber, defaultCountryCode)
        val encodedText = URLEncoder.encode(message, "UTF-8").replace("+", "%20")
        return "https://api.whatsapp.com/send?phone=$waDigits&text=$encodedText"
    }

    /**
     * Builds a concise spoken disambiguation prompt for duplicate contacts.
     */
    fun buildDisambiguationPrompt(candidates: List<ContactMatch>): String {
        val shown = candidates.take(4)
        val list = shown.mapIndexed { index, c ->
            val last4 = c.normalizedDigits.takeLast(4)
            "${index + 1}. ${c.displayName} (ending $last4)"
        }.joinToString(", ")
        return "I found multiple contacts: $list. Which one should I use?"
    }

    /**
     * Resolves a spoken choice ("first", "second", "2", or a contact name/last digits)
     * against the pending duplicate contact list.
     */
    fun matchCandidateBySpokenChoice(
        spokenText: String,
        candidates: List<ContactMatch>,
    ): ContactMatch? {
        val clean = spokenText.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (clean.isBlank() || candidates.isEmpty()) return null

        val ordinalIndex = when {
            clean in setOf("1", "one", "first", "number 1", "number one", "the first", "first one") -> 0
            clean in setOf("2", "two", "second", "number 2", "number two", "the second", "second one") -> 1
            clean in setOf("3", "three", "third", "number 3", "number three", "the third", "third one") -> 2
            clean in setOf("4", "four", "fourth", "number 4", "number four", "the fourth", "fourth one") -> 3
            else -> -1
        }
        if (ordinalIndex in candidates.indices) return candidates[ordinalIndex]

        val spokenDigits = digitsOnly(clean)
        if (spokenDigits.length >= 4) {
            candidates.firstOrNull { it.normalizedDigits.endsWith(spokenDigits) }?.let { return it }
        }

        val exactName = candidates.firstOrNull {
            it.displayName.lowercase(Locale.ROOT).trim() == clean
        }
        if (exactName != null) return exactName

        return candidates.firstOrNull {
            val lowerName = it.displayName.lowercase(Locale.ROOT)
            lowerName.contains(clean) || clean.contains(lowerName)
        }
    }
}

/**
 * Pure-JVM state machine driving multi-turn WhatsApp and Call voice workflows.
 *
 * Safety guarantees:
 * - Never triggers WhatsApp or a phone call without explicit YES confirmation.
 * - Clears state immediately upon confirmation so duplicate execution cannot occur.
 * - Cancels cleanly on NO / cancel / stop.
 */
class CommunicationFlowController {

    var state: CommunicationFlowState = CommunicationFlowState.Idle
        private set

    val isActive: Boolean
        get() = state !is CommunicationFlowState.Idle

    fun startWhatsAppWithMatches(
        query: String,
        matches: List<ContactMatch>,
        initialMessage: String? = null,
    ): CommunicationStep {
        val cleanMsg = initialMessage?.trim()?.takeIf { it.isNotBlank() }
        return when {
            matches.isEmpty() -> {
                reset()
                CommunicationStep.Canceled("I couldn't find $query in your contacts.")
            }
            matches.size == 1 -> {
                val contact = matches.first()
                if (cleanMsg != null) {
                    state = CommunicationFlowState.AwaitingWhatsAppConfirm(contact, cleanMsg)
                    CommunicationStep.Ask("Should I send '$cleanMsg' to ${contact.displayName} on WhatsApp?")
                } else {
                    state = CommunicationFlowState.AwaitingWhatsAppMessage(contact)
                    CommunicationStep.Ask("What should I send?")
                }
            }
            else -> {
                val limited = matches.take(4)
                state = CommunicationFlowState.AwaitingContactChoice(
                    isWhatsApp = true,
                    candidates = limited,
                    pendingMessage = cleanMsg,
                )
                CommunicationStep.Ask(CommunicationHelpers.buildDisambiguationPrompt(limited))
            }
        }
    }

    fun startCallWithMatches(
        query: String,
        matches: List<ContactMatch>,
    ): CommunicationStep {
        return when {
            matches.isEmpty() -> {
                reset()
                CommunicationStep.Canceled("I couldn't find $query in your contacts.")
            }
            matches.size == 1 -> {
                val contact = matches.first()
                state = CommunicationFlowState.AwaitingCallConfirm(contact)
                CommunicationStep.Ask("Should I call ${contact.displayName}?")
            }
            else -> {
                val limited = matches.take(4)
                state = CommunicationFlowState.AwaitingContactChoice(
                    isWhatsApp = false,
                    candidates = limited,
                    pendingMessage = null,
                )
                CommunicationStep.Ask(CommunicationHelpers.buildDisambiguationPrompt(limited))
            }
        }
    }

    fun handleReply(rawSpokenText: String): CommunicationStep {
        val current = state
        val trimmed = rawSpokenText.trim()
        if (current is CommunicationFlowState.Idle || trimmed.isBlank()) {
            return CommunicationStep.NotHandled
        }

        val normalized = normalizeBasic(trimmed)
        if (normalized in CANCEL_PHRASES) {
            val isWa = current is CommunicationFlowState.AwaitingWhatsAppMessage ||
                current is CommunicationFlowState.AwaitingWhatsAppConfirm ||
                (current is CommunicationFlowState.AwaitingContactChoice && current.isWhatsApp)
            reset()
            return CommunicationStep.Canceled(
                if (isWa) "Okay, canceled the WhatsApp message." else "Okay, canceled the call.",
            )
        }

        return when (current) {
            is CommunicationFlowState.AwaitingContactChoice -> {
                val chosen = CommunicationHelpers.matchCandidateBySpokenChoice(trimmed, current.candidates)
                if (chosen == null) {
                    CommunicationStep.Ask("Sorry, I didn't catch which contact. Say first, second, or the contact's full name.")
                } else if (current.isWhatsApp) {
                    val msg = current.pendingMessage
                    if (!msg.isNullOrBlank()) {
                        state = CommunicationFlowState.AwaitingWhatsAppConfirm(chosen, msg)
                        CommunicationStep.Ask("Should I send '$msg' to ${chosen.displayName} on WhatsApp?")
                    } else {
                        state = CommunicationFlowState.AwaitingWhatsAppMessage(chosen)
                        CommunicationStep.Ask("What should I send to ${chosen.displayName}?")
                    }
                } else {
                    state = CommunicationFlowState.AwaitingCallConfirm(chosen)
                    CommunicationStep.Ask("Should I call ${chosen.displayName}?")
                }
            }

            is CommunicationFlowState.AwaitingWhatsAppMessage -> {
                state = CommunicationFlowState.AwaitingWhatsAppConfirm(current.contact, trimmed)
                CommunicationStep.Ask("Should I send '$trimmed' to ${current.contact.displayName}?")
            }

            is CommunicationFlowState.AwaitingWhatsAppConfirm -> {
                when {
                    normalized in CONFIRM_PHRASES -> {
                        // Clear state FIRST to prevent duplicate opens.
                        reset()
                        CommunicationStep.ExecuteWhatsApp(current.contact, current.message)
                    }
                    normalized in DENY_PHRASES -> {
                        reset()
                        CommunicationStep.Canceled("Okay, I won't send that WhatsApp message.")
                    }
                    else -> {
                        CommunicationStep.Ask("Please say Yes to open WhatsApp or No to cancel.")
                    }
                }
            }

            is CommunicationFlowState.AwaitingCallConfirm -> {
                when {
                    normalized in CONFIRM_PHRASES -> {
                        // Clear state FIRST to prevent duplicate calls.
                        reset()
                        CommunicationStep.ExecuteCall(current.contact)
                    }
                    normalized in DENY_PHRASES -> {
                        reset()
                        CommunicationStep.Canceled("Okay, I won't place the call.")
                    }
                    else -> {
                        CommunicationStep.Ask("Please say Yes to call ${current.contact.displayName} or No to cancel.")
                    }
                }
            }

            CommunicationFlowState.Idle -> CommunicationStep.NotHandled
        }
    }

    fun reset() {
        state = CommunicationFlowState.Idle
    }

    private fun normalizeBasic(text: String): String =
        text.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    companion object {
        private val CONFIRM_PHRASES = setOf(
            "yes", "yeah", "yep", "yup", "sure", "ok", "okay", "yes send it",
            "send it", "go ahead", "confirm", "do it", "yes please", "call",
        )
        private val DENY_PHRASES = setOf(
            "no", "nope", "nah", "no thanks", "don t", "dont", "do not",
            "dont send", "don t send", "never mind", "nevermind", "no cancel",
        )
        private val CANCEL_PHRASES = setOf(
            "cancel", "stop", "abort", "never mind", "nevermind", "exit", "dismiss",
        )
    }
}
