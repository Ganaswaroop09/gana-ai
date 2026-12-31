package com.ganaai.app.actions

import java.util.Locale

sealed interface VoiceCommand {
    data object ConfirmYes : VoiceCommand
    data object ConfirmNo : VoiceCommand
    data object PowerOff : VoiceCommand
    data object OpenSettings : VoiceCommand
    data object TellTime : VoiceCommand
    data object TellDate : VoiceCommand
    data object MediaPause : VoiceCommand
    data object MediaResume : VoiceCommand
    data object MediaNext : VoiceCommand
    data object MediaPrevious : VoiceCommand
    data class OpenApp(val appQuery: String) : VoiceCommand
    data class CloseApp(val appQuery: String) : VoiceCommand
    data class SendWhatsAppMessage(val contactQuery: String, val message: String? = null) : VoiceCommand
    data class CallContact(val contactQuery: String) : VoiceCommand
    data class SearchWeb(val query: String) : VoiceCommand
    data class SearchYouTube(val query: String) : VoiceCommand
    data class PlayYouTube(val query: String) : VoiceCommand
    data class SearchSpotify(val query: String) : VoiceCommand
    data class PlaySpotify(val query: String) : VoiceCommand
    data class SearchInActiveApp(val query: String, val targetPackage: String?) : VoiceCommand
    data object ScrollDown : VoiceCommand
    data object ScrollUp : VoiceCommand
    data class ClickText(val text: String) : VoiceCommand
    data class Compound(val steps: List<VoiceCommand>) : VoiceCommand
    data class Unsupported(val spokenText: String) : VoiceCommand
}

object VoiceCommandParser {

    private val YES_PHRASES = setOf(
        "yes",
        "yeah",
        "yep",
        "yup",
        "sure",
        "ok",
        "okay",
        "yes please",
        "go ahead",
        "continue",
        "one more",
        "another",
    )

    private val SCROLL_DOWN_PHRASES = setOf(
        "scroll down",
        "scroll",
        "page down",
        "go down",
        "move down",
        "next page",
    )

    private val SCROLL_UP_PHRASES = setOf(
        "scroll up",
        "page up",
        "go up",
        "move up",
        "previous page",
    )

    private val CLICK_PATTERNS = listOf(
        Regex("^(?:click|tap|press|select|open) (?:on )?(?:the )?(.+)$"),
    )

    private val NO_PHRASES = setOf(
        "no",
        "nope",
        "nah",
        "no thanks",
        "no thank you",
        "nothing",
        "nothing else",
        "that s all",
        "thats all",
        "all good",
        "i m good",
        "im good",
        "i am good",
        "not now",
        "stop",
        "cancel",
        "close",
        "dismiss",
        "bye",
        "goodbye",
        "exit",
    )

    private val POWER_OFF_PHRASES = setOf(
        "pipo out of the screen",
        "pipo out of screen",
        "out of the screen",
        "out of screen",
    )

    private val OPEN_PREFIXES = listOf(
        "can you please open ",
        "could you please open ",
        "please open ",
        "can you open ",
        "could you open ",
        "open up ",
        "open the ",
        "open ",
        "launch the ",
        "launch ",
        "start the ",
        "start ",
        "run ",
    )

    private val CLOSE_PREFIXES = listOf(
        "can you please close ",
        "could you please close ",
        "please close ",
        "can you close ",
        "could you close ",
        "close up ",
        "close the ",
        "close ",
        "quit the ",
        "quit ",
        "exit the ",
        "exit ",
    )

    private val MEDIA_PAUSE_PHRASES = setOf(
        "pause",
        "pause music",
        "pause song",
        "pause the music",
        "pause the song",
        "pause video",
        "pause the video",
        "pause playback",
        "pause media",
        "stop music",
        "stop the music",
        "stop song",
        "stop the song",
        "stop playing",
        "stop playback",
        "stop media",
        "stop the video",
        "stop video",
    )

    private val MEDIA_RESUME_PHRASES = setOf(
        "resume",
        "resume music",
        "resume song",
        "resume the music",
        "resume the song",
        "resume video",
        "resume the video",
        "resume playback",
        "resume media",
        "continue playing",
        "unpause",
    )

    private val MEDIA_NEXT_PHRASES = setOf(
        "next",
        "next song",
        "next track",
        "next video",
        "skip",
        "skip song",
        "skip track",
        "skip this song",
        "skip video",
        "play next",
    )

    private val MEDIA_PREVIOUS_PHRASES = setOf(
        "previous",
        "previous song",
        "previous track",
        "previous video",
        "last song",
        "last track",
        "go back song",
        "play previous",
    )

    private val YOUTUBE_PLAY_PATTERNS = listOf(
        Regex("^play (.+) on youtube$"),
        Regex("^play (.+) in youtube$"),
        Regex("^youtube play (.+)$"),
        Regex("^watch (.+) on youtube$"),
    )

    private val YOUTUBE_SEARCH_PATTERNS = listOf(
        Regex("^search (.+) on youtube$"),
        Regex("^search (.+) in youtube$"),
        Regex("^search (?:on )?youtube for (.+)$"),
        Regex("^youtube search (?:for )?(.+)$"),
        Regex("^find (.+) on youtube$"),
        Regex("^look up (.+) on youtube$"),
    )

    private val SPOTIFY_PLAY_PATTERNS = listOf(
        Regex("^play (.+) on spotify$"),
        Regex("^play (.+) in spotify$"),
        Regex("^spotify play (.+)$"),
    )

    private val SPOTIFY_SEARCH_PATTERNS = listOf(
        Regex("^search (.+) on spotify$"),
        Regex("^search (.+) in spotify$"),
        Regex("^search (?:on )?spotify for (.+)$"),
        Regex("^spotify search (?:for )?(.+)$"),
        Regex("^find (.+) on spotify$"),
        Regex("^look up (.+) on spotify$"),
    )

    private val EXPLICIT_WEB_SEARCH_PATTERNS = listOf(
        Regex("^search (.+) on google$"),
        Regex("^find (.+) on google$"),
        Regex("^look up (.+) on google$"),
        Regex("^search google for (.+)$"),
        Regex("^google search (?:for )?(.+)$"),
        Regex("^google (.+)$"),
        Regex("^search the web for (.+)$"),
        Regex("^search web for (.+)$"),
        Regex("^search (.+) on the web$"),
        Regex("^search (.+) online$"),
    )

    private val GENERIC_SEARCH_PATTERNS = listOf(
        Regex("^search for (.+)$"),
        Regex("^search (.+)$"),
        Regex("^look up (.+)$"),
    )

    // Pair(regex, messageFirst): true when group1=message & group2=contact, false when group1=contact & group2=message
    private val WHATSAPP_WITH_MESSAGE_PATTERNS = listOf(
        // "Send good morning message to Bro in WhatsApp"
        Regex("^send (.+?) message to (.+?) (?:in|on) whatsapp$") to true,
        // "Send hello to Mom in WhatsApp"
        Regex("^send (.+?) to (.+?) (?:in|on) whatsapp$") to true,
        // "Send hello on WhatsApp to Mom"
        Regex("^send (.+?) (?:in|on) whatsapp to (.+)$") to true,
        // "In WhatsApp send hello to Mom"
        Regex("^(?:in|on) whatsapp send (.+?) (?:message )?to (.+)$") to true,
        // "Send a WhatsApp message to Bro saying good morning" / "Message Rahul saying I will call you later"
        Regex("^(?:send (?:a )?(?:whatsapp )?(?:message )?to|whatsapp|message) (.+?) (?:saying|that says|text) (.+)$") to false,
    )

    private val WHATSAPP_FILLER_MESSAGES = setOf(
        "a", "a message", "message", "whatsapp", "a whatsapp", "a whatsapp message", "chat", "a chat",
    )

    private val WHATSAPP_PATTERNS = listOf(
        Regex("^send (?:a )?whatsapp message to (.+)$"),
        Regex("^send whatsapp to (.+)$"),
        Regex("^send (?:a )?message to (.+) (?:in|on) whatsapp$"),
        Regex("^message (.+) (?:in|on) whatsapp$"),
        Regex("^find (.+) (?:in|on) whatsapp$"),
        Regex("^whatsapp (.+)$"),
    )

    private val CALL_PATTERNS = listOf(
        Regex("^make a (?:phone )?call to (.+)$"),
        Regex("^call (.+)$"),
        Regex("^phone (.+)$"),
        Regex("^dial (.+)$"),
    )

    fun parse(
        rawText: String,
        isFollowUp: Boolean = false,
        activeAppPackage: String? = null,
        preferActiveAppSearch: Boolean = false,
    ): VoiceCommand {
        val text = normalize(rawText)

        if (text.isBlank()) {
            return VoiceCommand.Unsupported(rawText.trim())
        }

        // Power / Standby voice command ("Pipo, out of the screen").
        // Intentionally NO wake-up / "come back" command — manual activation only.
        if (text in POWER_OFF_PHRASES) {
            return VoiceCommand.PowerOff
        }

        // Check YES/NO replies first during follow-up phase
        if (isFollowUp) {
            if (text in YES_PHRASES) return VoiceCommand.ConfirmYes
            if (text in NO_PHRASES) return VoiceCommand.ConfirmNo
            if (text.startsWith("no ") && text.split(' ').size <= 4) return VoiceCommand.ConfirmNo
            if (text.startsWith("yes ") && text.split(' ').size <= 3) return VoiceCommand.ConfirmYes
        } else if (text in setOf("cancel", "close", "dismiss", "stop", "exit", "goodbye", "bye")) {
            return VoiceCommand.ConfirmNo
        }

        // Compound command: e.g. "Open YouTube and search for C language tutorials"
        val compound = tryParseCompound(text)
        if (compound != null) {
            return compound
        }

        return parseSingle(
            text = text,
            rawText = rawText,
            activeAppPackage = activeAppPackage,
            preferActiveAppSearch = preferActiveAppSearch,
        )
    }

    private fun tryParseCompound(text: String): VoiceCommand.Compound? {
        val splitters = listOf(" and then ", " then ", " and ")
        for (splitter in splitters) {
            val idx = text.indexOf(splitter)
            if (idx <= 0) continue
            val firstPart = text.substring(0, idx).trim()
            val secondPart = text.substring(idx + splitter.length).trim()
            if (firstPart.isBlank() || secondPart.isBlank()) continue

            val firstCmd = parseSingle(firstPart, firstPart)
            if (firstCmd is VoiceCommand.Unsupported) continue

            val secondCmd = when {
                firstCmd is VoiceCommand.OpenApp && firstCmd.appQuery.contains("youtube") &&
                    (secondPart.startsWith("play ") || secondPart.startsWith("watch ")) -> {
                    val query = secondPart
                        .replace(Regex("^(?:play |watch )"), "")
                        .removeSuffix(" on youtube")
                        .trim()
                    if (query.isNotBlank()) VoiceCommand.PlayYouTube(query) else VoiceCommand.Unsupported(secondPart)
                }
                firstCmd is VoiceCommand.OpenApp && firstCmd.appQuery.contains("youtube") &&
                    (secondPart.startsWith("search ") || secondPart.startsWith("find ") || secondPart.startsWith("look up ")) -> {
                    val query = secondPart
                        .replace(Regex("^(?:search (?:for |on youtube for )?|find |look up )"), "")
                        .removeSuffix(" on youtube")
                        .trim()
                    if (query.isNotBlank()) VoiceCommand.SearchYouTube(query) else VoiceCommand.Unsupported(secondPart)
                }
                firstCmd is VoiceCommand.OpenApp && firstCmd.appQuery.contains("spotify") &&
                    secondPart.startsWith("play ") -> {
                    val query = secondPart
                        .removePrefix("play ")
                        .removeSuffix(" on spotify")
                        .trim()
                    if (query.isNotBlank()) VoiceCommand.PlaySpotify(query) else VoiceCommand.PlaySpotify("music")
                }
                firstCmd is VoiceCommand.OpenApp && firstCmd.appQuery.contains("spotify") &&
                    (secondPart.startsWith("search ") || secondPart.startsWith("find ") || secondPart.startsWith("look up ")) -> {
                    val query = secondPart
                        .replace(Regex("^(?:search (?:for |on spotify for )?|find |look up )"), "")
                        .removeSuffix(" on spotify")
                        .trim()
                    if (query.isNotBlank()) VoiceCommand.SearchSpotify(query) else VoiceCommand.Unsupported(secondPart)
                }
                firstCmd is VoiceCommand.OpenApp && firstCmd.appQuery.contains("whatsapp") &&
                    (secondPart.startsWith("find ") || secondPart.startsWith("search ") || secondPart.startsWith("look up ")) -> {
                    val contact = secondPart
                        .replace(Regex("^(?:find |search (?:for )?|look up )"), "")
                        .removeSuffix(" in whatsapp")
                        .removeSuffix(" on whatsapp")
                        .trim()
                    if (contact.isNotBlank()) {
                        VoiceCommand.SendWhatsAppMessage(contactQuery = contact, message = null)
                    } else {
                        VoiceCommand.Unsupported(secondPart)
                    }
                }
                else -> parseSingle(secondPart, secondPart)
            }

            if (secondCmd !is VoiceCommand.Unsupported) {
                return VoiceCommand.Compound(listOf(firstCmd, secondCmd))
            }
        }
        return null
    }

    private fun parseSingle(
        text: String,
        rawText: String,
        activeAppPackage: String? = null,
        preferActiveAppSearch: Boolean = false,
    ): VoiceCommand {
        // Screen actions, handled by the accessibility service when the user has enabled it
        if (text in SCROLL_DOWN_PHRASES) return VoiceCommand.ScrollDown
        if (text in SCROLL_UP_PHRASES) return VoiceCommand.ScrollUp
        for (regex in CLICK_PATTERNS) {
            val target = regex.matchEntire(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            // "open app" stays an app launch; only a plain click/tap becomes a screen action.
            if (target.isNotBlank() && !text.startsWith("open ")) {
                return VoiceCommand.ClickText(target)
            }
        }

        // Media transport controls
        if (text in MEDIA_PAUSE_PHRASES) return VoiceCommand.MediaPause
        if (text in MEDIA_RESUME_PHRASES) return VoiceCommand.MediaResume
        if (text in MEDIA_NEXT_PHRASES) return VoiceCommand.MediaNext
        if (text in MEDIA_PREVIOUS_PHRASES) return VoiceCommand.MediaPrevious

        // Communication Assistant commands (WhatsApp message & Phone call)
        val commText = text
            .removePrefix("hey pipo ")
            .removePrefix("pipo ")
            .removePrefix("please ")
            .trim()
        for ((regex, messageFirst) in WHATSAPP_WITH_MESSAGE_PATTERNS) {
            val match = regex.matchEntire(commText) ?: continue
            val g1 = match.groupValues.getOrNull(1)?.trim().orEmpty()
            val g2 = match.groupValues.getOrNull(2)?.trim().orEmpty()
            val msg = if (messageFirst) g1 else g2
            val contact = (if (messageFirst) g2 else g1)
                .removeSuffix(" please")
                .trim()
            if (contact.isNotBlank() && msg.isNotBlank() && msg !in WHATSAPP_FILLER_MESSAGES) {
                return VoiceCommand.SendWhatsAppMessage(contactQuery = contact, message = msg)
            }
        }
        for (regex in WHATSAPP_PATTERNS) {
            val match = regex.matchEntire(commText)
            val contact = match?.groupValues?.getOrNull(1)?.removeSuffix(" please")?.trim().orEmpty()
            if (contact.isNotBlank()) {
                return VoiceCommand.SendWhatsAppMessage(contactQuery = contact, message = null)
            }
        }
        for (regex in CALL_PATTERNS) {
            val match = regex.matchEntire(commText)
            val contact = match?.groupValues?.getOrNull(1)?.removeSuffix(" please")?.trim().orEmpty()
            if (contact.isNotBlank() && contact != "back") {
                return VoiceCommand.CallContact(contactQuery = contact)
            }
        }

        // Time
        val asksTime = text.contains("time") && (
            text.contains("what") ||
                text.contains("tell") ||
                text.contains("current") ||
                text.contains("now") ||
                text == "time"
            )
        if (asksTime) {
            return VoiceCommand.TellTime
        }

        // Date
        val asksDate = (text.contains("date") || text.contains("what day")) && (
            text.contains("what") ||
                text.contains("tell") ||
                text.contains("today") ||
                text.contains("todays") ||
                text.contains("current") ||
                text == "date"
            )
        if (asksDate) {
            return VoiceCommand.TellDate
        }

        // Explicit YouTube play ("Play Believer on YouTube")
        for (regex in YOUTUBE_PLAY_PATTERNS) {
            val match = regex.matchEntire(text)
            val query = match?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (query.isNotBlank()) {
                return VoiceCommand.PlayYouTube(query)
            }
        }

        // Explicit YouTube search ("Search Python tutorials on YouTube")
        for (regex in YOUTUBE_SEARCH_PATTERNS) {
            val match = regex.matchEntire(text)
            val query = match?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (query.isNotBlank()) {
                return VoiceCommand.SearchYouTube(query)
            }
        }

        // Explicit Spotify play ("Play music on Spotify", "Play Believer on Spotify")
        for (regex in SPOTIFY_PLAY_PATTERNS) {
            val match = regex.matchEntire(text)
            val query = match?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (query.isNotBlank()) {
                return VoiceCommand.PlaySpotify(query)
            }
        }

        // Explicit Spotify search ("Search Arijit Singh on Spotify")
        for (regex in SPOTIFY_SEARCH_PATTERNS) {
            val match = regex.matchEntire(text)
            val query = match?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (query.isNotBlank()) {
                return VoiceCommand.SearchSpotify(query)
            }
        }

        // Explicit Google / web search always targets Google
        for (regex in EXPLICIT_WEB_SEARCH_PATTERNS) {
            val match = regex.matchEntire(text)
            val query = match?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (query.isNotBlank()) {
                return VoiceCommand.SearchWeb(query)
            }
        }

        // Generic search ("Search MCM", "Search for ...", "Look up ...")
        // Route inside the currently open app when known, or report honestly from overlay if unknown.
        for (regex in GENERIC_SEARCH_PATTERNS) {
            val match = regex.matchEntire(text)
            val query = match?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (query.isNotBlank()) {
                val cleanPkg = activeAppPackage?.trim()?.takeIf { it.isNotBlank() }
                return when {
                    cleanPkg != null -> VoiceCommand.SearchInActiveApp(
                        query = query,
                        targetPackage = cleanPkg,
                    )
                    preferActiveAppSearch -> VoiceCommand.SearchInActiveApp(
                        query = query,
                        targetPackage = null,
                    )
                    else -> VoiceCommand.SearchWeb(query)
                }
            }
        }

        // Dynamic app opening: strip polite prefix and extract app name
        for (prefix in OPEN_PREFIXES) {
            if (text.startsWith(prefix)) {
                val appQuery = text
                    .removePrefix(prefix)
                    .removeSuffix(" app")
                    .removeSuffix(" please")
                    .trim()
                if (appQuery == "settings" || appQuery == "setting" || appQuery == "phone settings" || appQuery == "system settings") {
                    return VoiceCommand.OpenSettings
                }
                if (appQuery.isNotBlank()) {
                    return VoiceCommand.OpenApp(appQuery)
                }
            }
        }

        // Dynamic app closing: strip polite prefix and extract app name
        for (prefix in CLOSE_PREFIXES) {
            if (text.startsWith(prefix)) {
                val appQuery = text
                    .removePrefix(prefix)
                    .removeSuffix(" app")
                    .removeSuffix(" please")
                    .trim()
                if (appQuery.isNotBlank()) {
                    return VoiceCommand.CloseApp(appQuery)
                }
            }
        }

        // Exact bare "settings"
        if (text == "settings" || text == "setting") {
            return VoiceCommand.OpenSettings
        }

        return VoiceCommand.Unsupported(rawText.trim())
    }

    private fun normalize(raw: String): String = raw
        .lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9\\s]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
}
