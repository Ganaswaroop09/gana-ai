package com.ganaai.app.actions

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import com.ganaai.app.GanaApplication
import com.ganaai.app.accessibility.ScreenActionService
import com.ganaai.app.ai.AiAction
import com.ganaai.app.ai.AiActionType
import com.ganaai.app.integrations.SpotifyManager
import java.net.URLEncoder
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ActionResult(
    val succeeded: Boolean,
    val replyText: String,
    val actionSummary: String? = null,
    val clarificationCandidates: List<LaunchableApp> = emptyList(),
    val pendingConfirmationAction: AiAction? = null,
    val shouldScheduleFollowUp: Boolean = true,
)

class DeviceActionExecutor(private val context: Context) {

    private val appsMatcher = InstalledAppsMatcher(context)
    private val mediaController = MediaPlaybackController(context)
    private val spotifyManager: SpotifyManager?
        get() = (context.applicationContext as? GanaApplication)?.spotifyManager

    fun execute(command: VoiceCommand): ActionResult = when (command) {
        VoiceCommand.ConfirmYes -> ActionResult(
            succeeded = true,
            replyText = "",
            shouldScheduleFollowUp = false,
        )
        VoiceCommand.ConfirmNo -> ActionResult(
            succeeded = true,
            replyText = "",
            shouldScheduleFollowUp = false,
        )
        VoiceCommand.PowerOff -> ActionResult(
            succeeded = true,
            replyText = "",
            shouldScheduleFollowUp = false,
        )
        VoiceCommand.OpenSettings -> openSettings()
        VoiceCommand.TellTime -> tellCurrentTime()
        VoiceCommand.TellDate -> tellTodayDate()
        VoiceCommand.MediaPause -> handleMediaPause()
        VoiceCommand.MediaResume -> handleMediaResume()
        VoiceCommand.MediaNext -> handleMediaNext()
        VoiceCommand.MediaPrevious -> handleMediaPrevious()
        is VoiceCommand.OpenApp -> openAppDynamically(command.appQuery)
        is VoiceCommand.CloseApp -> closeApp(command.appQuery)
        is VoiceCommand.SendWhatsAppMessage -> ActionResult(
            succeeded = false,
            replyText = "Use floating Pipo voice assistant to confirm and send a WhatsApp message to ${command.contactQuery}.",
            shouldScheduleFollowUp = false,
        )
        is VoiceCommand.CallContact -> ActionResult(
            succeeded = false,
            replyText = "Use floating Pipo voice assistant to confirm and call ${command.contactQuery}.",
            shouldScheduleFollowUp = false,
        )
        is VoiceCommand.SearchWeb -> searchWeb(command.query)
        is VoiceCommand.SearchYouTube -> searchYouTube(command.query)
        is VoiceCommand.PlayYouTube -> playYouTube(command.query)
        is VoiceCommand.SearchSpotify -> searchSpotify(command.query)
        is VoiceCommand.PlaySpotify -> playSpotify(command.query)
        is VoiceCommand.SearchInActiveApp -> searchInActiveApp(command.query, command.targetPackage)
        VoiceCommand.ScrollDown -> screenScroll(forward = true)
        VoiceCommand.ScrollUp -> screenScroll(forward = false)
        is VoiceCommand.ClickText -> screenClick(command.text)
        is VoiceCommand.Compound -> executeCompound(command.steps)
        is VoiceCommand.Unsupported -> ActionResult(
            succeeded = false,
            replyText = "I can open installed apps, search or open media in YouTube and Spotify, control playback, search Google, or tell you the time and date.",
        )
    }

    /**
     * Executes strictly allowlisted [AiAction] entries sequentially.
     * Any action flagged with [AiAction.requiresConfirmation] pauses and asks the user first.
     */
    /**
     * Runs the model's actions. [skipConfirmation] is used by the overlay when the user has
     * just answered the confirmation prompt, so the same action does not ask again.
     */
    fun executeAiActions(
        actions: List<AiAction>,
        defaultReply: String,
        skipConfirmation: Boolean = false,
    ): ActionResult {
        val executable = actions.filter {
            it.type != AiActionType.ANSWER_QUESTION &&
                it.type != AiActionType.CLARIFY &&
                it.type != AiActionType.UNSUPPORTED
        }
        if (executable.isEmpty()) {
            val clarifyOrUnsupported = actions.firstOrNull {
                it.type == AiActionType.CLARIFY || it.type == AiActionType.UNSUPPORTED
            }
            return ActionResult(
                succeeded = clarifyOrUnsupported?.type != AiActionType.UNSUPPORTED,
                replyText = defaultReply,
                actionSummary = null,
            )
        }

        // Check for any action requiring confirmation before running side effects
        val needsConfirm = if (skipConfirmation) null else executable.firstOrNull { it.requiresConfirmation }
        if (needsConfirm != null) {
            return ActionResult(
                succeeded = false,
                replyText = defaultReply.ifBlank {
                    "Please confirm before I perform that action."
                },
                actionSummary = "CONFIRM:${needsConfirm.type.name}",
                pendingConfirmationAction = needsConfirm,
                shouldScheduleFollowUp = false,
            )
        }

        // If compound OPEN_APP(YouTube) + YOUTUBE_SEARCH, perform YOUTUBE_SEARCH directly
        // so the YouTube app opens straight to search results cleanly without racing two intents.
        val normalizedSteps = simplifyAppMediaCompound(executable)

        val summaries = mutableListOf<String>()
        var lastResult: ActionResult? = null
        for (action in normalizedSteps) {
            val stepResult = when (action.type) {
                AiActionType.OPEN_APP -> openAppDynamically(action.target)
                AiActionType.OPEN_SETTINGS -> openSettings()
                AiActionType.WEB_SEARCH -> searchWeb(action.query)
                AiActionType.YOUTUBE_SEARCH -> searchYouTube(action.query)
                AiActionType.YOUTUBE_PLAY -> playYouTube(action.query)
                AiActionType.SPOTIFY_SEARCH -> searchSpotify(action.query)
                AiActionType.SPOTIFY_PLAY -> playSpotify(action.query)
                AiActionType.MEDIA_PAUSE -> handleMediaPause()
                AiActionType.MEDIA_RESUME -> handleMediaResume()
                AiActionType.MEDIA_NEXT -> handleMediaNext()
                AiActionType.MEDIA_PREVIOUS -> handleMediaPrevious()
                AiActionType.WHATSAPP_MESSAGE -> handleWhatsAppMessage(action.target, action.query)
                AiActionType.TELL_TIME -> tellCurrentTime()
                AiActionType.TELL_DATE -> tellTodayDate()
                AiActionType.ANSWER_QUESTION,
                AiActionType.CLARIFY,
                AiActionType.UNSUPPORTED,
                -> continue
            }
            lastResult = stepResult
            stepResult.actionSummary?.let { summaries.add(it) }
            if (stepResult.clarificationCandidates.isNotEmpty() || !stepResult.succeeded) {
                return stepResult.copy(
                    actionSummary = summaries.joinToString(" → ").ifBlank { stepResult.actionSummary },
                )
            }
        }

        val combinedSummary = summaries.joinToString(" → ").ifBlank { null }
        val finalReply = when {
            lastResult == null -> defaultReply
            // Always prefer exact device/honest status text for time, date, Spotify play, YouTube play, and media controls
            normalizedSteps.size == 1 && normalizedSteps[0].type in setOf(
                AiActionType.TELL_TIME,
                AiActionType.TELL_DATE,
                AiActionType.YOUTUBE_PLAY,
                AiActionType.SPOTIFY_PLAY,
                AiActionType.MEDIA_PAUSE,
                AiActionType.MEDIA_RESUME,
                AiActionType.MEDIA_NEXT,
                AiActionType.MEDIA_PREVIOUS,
            ) -> lastResult.replyText
            defaultReply.isNotBlank() && defaultReply != "Done, running your steps." -> defaultReply
            else -> lastResult.replyText
        }
        return ActionResult(
            succeeded = lastResult?.succeeded ?: true,
            replyText = finalReply,
            actionSummary = combinedSummary,
        )
    }

    private fun simplifyAppMediaCompound(actions: List<AiAction>): List<AiAction> {
        if (actions.size < 2) return actions
        val result = mutableListOf<AiAction>()
        var i = 0
        while (i < actions.size) {
            val current = actions[i]
            val next = actions.getOrNull(i + 1)
            val normTarget = InstalledAppsMatcher.normalize(current.target)
            val isRedundantYouTubeOpen = current.type == AiActionType.OPEN_APP &&
                normTarget.contains("youtube") &&
                (next?.type == AiActionType.YOUTUBE_SEARCH || next?.type == AiActionType.YOUTUBE_PLAY)
            val isRedundantSpotifyOpen = current.type == AiActionType.OPEN_APP &&
                normTarget.contains("spotify") &&
                (next?.type == AiActionType.SPOTIFY_SEARCH || next?.type == AiActionType.SPOTIFY_PLAY)

            if (isRedundantYouTubeOpen || isRedundantSpotifyOpen) {
                result.add(next!!)
                i += 2
            } else {
                result.add(current)
                i += 1
            }
        }
        return result
    }

    private fun executeCompound(steps: List<VoiceCommand>): ActionResult {
        if (steps.isEmpty()) {
            return ActionResult(false, "I didn't find any actions to run.")
        }
        val mapped = steps.mapNotNull { step ->
            when (step) {
                is VoiceCommand.OpenApp -> AiAction(AiActionType.OPEN_APP, target = step.appQuery)
                VoiceCommand.OpenSettings -> AiAction(AiActionType.OPEN_SETTINGS)
                is VoiceCommand.SearchWeb -> AiAction(AiActionType.WEB_SEARCH, query = step.query)
                is VoiceCommand.SearchYouTube -> AiAction(AiActionType.YOUTUBE_SEARCH, query = step.query)
                is VoiceCommand.PlayYouTube -> AiAction(AiActionType.YOUTUBE_PLAY, target = "YouTube", query = step.query)
                is VoiceCommand.SearchSpotify -> AiAction(AiActionType.SPOTIFY_SEARCH, target = "Spotify", query = step.query)
                is VoiceCommand.PlaySpotify -> AiAction(AiActionType.SPOTIFY_PLAY, target = "Spotify", query = step.query)
                VoiceCommand.MediaPause -> AiAction(AiActionType.MEDIA_PAUSE)
                VoiceCommand.MediaResume -> AiAction(AiActionType.MEDIA_RESUME)
                VoiceCommand.MediaNext -> AiAction(AiActionType.MEDIA_NEXT)
                VoiceCommand.MediaPrevious -> AiAction(AiActionType.MEDIA_PREVIOUS)
                VoiceCommand.TellTime -> AiAction(AiActionType.TELL_TIME)
                VoiceCommand.TellDate -> AiAction(AiActionType.TELL_DATE)
                else -> null
            }
        }
        return executeAiActions(mapped, defaultReply = "Done, running your steps.")
    }

    fun tryOpenFromCandidates(
        spokenText: String,
        candidates: List<LaunchableApp>,
    ): ActionResult? {
        if (candidates.isEmpty()) return null
        return when (val match = appsMatcher.match(spokenText, candidates)) {
            is AppMatchResult.Exact -> launchApp(match.app)
            is AppMatchResult.Ambiguous -> ActionResult(
                succeeded = false,
                replyText = buildClarificationPrompt(match.candidates),
                clarificationCandidates = match.candidates,
                shouldScheduleFollowUp = false,
            )
            AppMatchResult.NotFound -> null
        }
    }

    private fun isPackageInstalled(packageName: String): Boolean {
        return try {
            context.packageManager.getLaunchIntentForPackage(packageName) != null
        } catch (_: Exception) {
            false
        }
    }

    private fun searchYouTube(rawQuery: String): ActionResult {
        val query = rawQuery.trim()
        if (query.isBlank()) {
            return ActionResult(false, "What would you like me to search on YouTube?")
        }
        val ytPackage = "com.google.android.youtube"
        if (!isPackageInstalled(ytPackage)) {
            return ActionResult(
                succeeded = false,
                replyText = "YouTube isn't installed on this phone.",
            )
        }
        val encoded = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        val appIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$encoded"))
            .setPackage(ytPackage)
        Log.d("GanaActionRouter", "YOUTUBE_SEARCH query='$query' -> $ytPackage")
        return if (startActivitySafely(appIntent)) {
            ActionResult(
                succeeded = true,
                replyText = "Searching YouTube for $query.",
                actionSummary = "YOUTUBE_SEARCH:$query",
            )
        } else {
            ActionResult(false, "I couldn't open YouTube search right now.")
        }
    }

    private fun playYouTube(rawQuery: String): ActionResult {
        val query = rawQuery.trim()
        if (query.isBlank()) {
            return ActionResult(false, "What would you like to play on YouTube?")
        }
        val ytPackage = "com.google.android.youtube"
        if (!isPackageInstalled(ytPackage)) {
            return ActionResult(
                succeeded = false,
                replyText = "YouTube isn't installed on this phone.",
            )
        }
        val encoded = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        val appIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$encoded"))
            .setPackage(ytPackage)
        Log.d("GanaActionRouter", "YOUTUBE_PLAY query='$query' -> $ytPackage")
        return if (startActivitySafely(appIntent)) {
            // Honest status: YouTube Android app does not expose unauthenticated auto-play.
            ActionResult(
                succeeded = true,
                replyText = "Opened YouTube results for $query. Tap a video to start playback.",
                actionSummary = "YOUTUBE_PLAY:$query",
            )
        } else {
            ActionResult(false, "I couldn't open YouTube for $query right now.")
        }
    }

    private fun searchSpotify(rawQuery: String): ActionResult {
        val query = rawQuery.trim()
        if (query.isBlank()) {
            return ActionResult(false, "What would you like me to search on Spotify?")
        }
        val spotifyPackage = "com.spotify.music"
        if (!isPackageInstalled(spotifyPackage)) {
            return ActionResult(
                succeeded = false,
                replyText = "Spotify isn't installed on this phone.",
            )
        }
        val encoded = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        val spotifyIntent = Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:$encoded"))
            .setPackage(spotifyPackage)
        Log.d("GanaActionRouter", "SPOTIFY_SEARCH query='$query' -> $spotifyPackage")
        return if (startActivitySafely(spotifyIntent)) {
            ActionResult(
                succeeded = true,
                replyText = "Searching Spotify for $query.",
                actionSummary = "SPOTIFY_SEARCH:$query",
            )
        } else {
            ActionResult(false, "I couldn't open Spotify search right now.")
        }
    }

    private fun handleMediaPause(): ActionResult {
        val spotify = spotifyManager
        return if (spotify?.isConnected == true) spotify.pause() else mediaController.sendCommand(MediaControlCommand.PAUSE)
    }

    private fun handleMediaResume(): ActionResult {
        val spotify = spotifyManager
        return if (spotify?.isConnected == true) spotify.resume() else mediaController.sendCommand(MediaControlCommand.RESUME)
    }

    private fun handleMediaNext(): ActionResult {
        val spotify = spotifyManager
        return if (spotify?.isConnected == true) spotify.skipNext() else mediaController.sendCommand(MediaControlCommand.NEXT)
    }

    private fun handleMediaPrevious(): ActionResult {
        val spotify = spotifyManager
        return if (spotify?.isConnected == true) spotify.skipPrevious() else mediaController.sendCommand(MediaControlCommand.PREVIOUS)
    }

    private fun playSpotify(rawQuery: String): ActionResult {
        val spotify = spotifyManager
        if (spotify != null) {
            return spotify.playMusic(rawQuery)
        }
        val query = rawQuery.trim().ifBlank { "music" }
        val spotifyPackage = "com.spotify.music"
        if (!isPackageInstalled(spotifyPackage)) {
            return ActionResult(
                succeeded = false,
                replyText = "Spotify isn't installed on this phone.",
            )
        }
        return ActionResult(
            succeeded = false,
            replyText = "Spotify isn't connected yet. Open Gana AI Settings and tap Connect Spotify to authorize playback.",
        )
    }

    private fun searchWeb(rawQuery: String): ActionResult {
        val query = rawQuery.trim()
        if (query.isBlank()) {
            return ActionResult(false, "What would you like me to search on Google?")
        }
        val encoded = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        val browserIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.google.com/search?q=$encoded"),
        )
        return if (startActivitySafely(browserIntent)) {
            ActionResult(
                succeeded = true,
                replyText = "Searching Google for $query.",
                actionSummary = "WEB_SEARCH:$query",
            )
        } else {
            ActionResult(false, "I couldn't open a browser to search Google.")
        }
    }

    /**
     * Performs a search strictly inside the currently open foreground app.
     * Never silently redirects to Google when the active app is unknown or unsupported.
     */
    /**
     * Scrolls the screen through the accessibility service. Without that service enabled by
     * the user there is no way to do this, and Android gives no fallback, so say so plainly.
     */
    private fun screenScroll(forward: Boolean): ActionResult {
        if (!ScreenActionService.isAvailable()) {
            return ActionResult(
                succeeded = false,
                replyText = "To scroll for you I need the Gana AI accessibility service. " +
                    "Turn it on in Settings, Accessibility, Gana AI.",
                shouldScheduleFollowUp = false,
            )
        }
        val scrolled = ScreenActionService.instance?.scroll(forward) == true
        return if (scrolled) {
            ActionResult(
                succeeded = true,
                replyText = if (forward) "Scrolled down." else "Scrolled up.",
                actionSummary = if (forward) "SCROLL_DOWN" else "SCROLL_UP",
            )
        } else {
            ActionResult(
                succeeded = false,
                replyText = "There's nothing scrollable on this screen right now.",
                shouldScheduleFollowUp = false,
            )
        }
    }

    /** Taps the first thing on screen whose visible text matches what the user said. */
    private fun screenClick(target: String): ActionResult {
        val cleaned = target.trim()
        if (cleaned.isBlank()) {
            return ActionResult(false, "What should I tap?")
        }
        if (!ScreenActionService.isAvailable()) {
            return ActionResult(
                succeeded = false,
                replyText = "To tap things on screen I need the Gana AI accessibility service. " +
                    "Turn it on in Settings, Accessibility, Gana AI.",
                shouldScheduleFollowUp = false,
            )
        }
        val clicked = ScreenActionService.instance?.clickByText(cleaned) == true
        return if (clicked) {
            ActionResult(
                succeeded = true,
                replyText = "Tapped $cleaned.",
                actionSummary = "CLICK:$cleaned",
            )
        } else {
            ActionResult(
                succeeded = false,
                replyText = "I couldn't find \"$cleaned\" on this screen.",
                shouldScheduleFollowUp = false,
            )
        }
    }

    /**
     * Runs an in-app search only when the active app actually has a search route.
     * Returns null when it does not, so the caller can fall back to a web search.
     */
    fun searchInActiveAppOrNull(rawQuery: String, targetPackage: String?): ActionResult? {
        val query = rawQuery.trim()
        val pkg = targetPackage?.trim()?.takeIf { it.isNotBlank() } ?: return null
        if (query.isBlank()) return null
        if (InAppSearchRouter.buildPlan(pkg, resolveAppLabel(pkg), query) == null) return null
        return searchInActiveApp(query, pkg)
    }

    private fun searchInActiveApp(rawQuery: String, targetPackage: String?): ActionResult {
        val query = rawQuery.trim()
        if (query.isBlank()) {
            return ActionResult(false, "What would you like me to search for?")
        }
        val pkg = targetPackage?.trim()?.takeIf { it.isNotBlank() }
            ?: run {
                Log.d("GanaActionRouter", "In-app search aborted: no active app detected for query='$query'")
                return ActionResult(
                    succeeded = false,
                    replyText = "I couldn't detect which app is open right now. Enable Usage Access in Permissions so I can search inside the open app, or say \"Search $query on Google\".",
                )
            }

        val appLabel = resolveAppLabel(pkg)
        val plan = InAppSearchRouter.buildPlan(pkg, appLabel, query)
        if (plan != null) {
            Log.d("GanaActionRouter", "Routing query='$query' -> pkg=$pkg ($appLabel) via ${plan.strategyName}")
            val intent = InAppSearchRouter.toIntent(plan, query)
            if (startActivitySafely(intent)) {
                return ActionResult(
                    succeeded = true,
                    replyText = plan.replyText,
                    actionSummary = "IN_APP_SEARCH:$pkg:$query",
                )
            }
            Log.w("GanaActionRouter", "Failed to launch ${plan.strategyName} for pkg=$pkg")
            return ActionResult(
                succeeded = false,
                replyText = "I couldn't open search inside $appLabel right now.",
            )
        }

        // Dynamic ACTION_SEARCH for any installed app that supports Android search intents
        val dynamicSearchIntent = Intent(Intent.ACTION_SEARCH).apply {
            putExtra(SearchManager.QUERY, query)
            setPackage(pkg)
        }
        val canHandleDynamicSearch = try {
            dynamicSearchIntent.resolveActivity(context.packageManager) != null
        } catch (_: Exception) {
            false
        }
        if (canHandleDynamicSearch && startActivitySafely(dynamicSearchIntent)) {
            Log.d("GanaActionRouter", "Routing query='$query' -> pkg=$pkg ($appLabel) via dynamic_action_search")
            return ActionResult(
                succeeded = true,
                replyText = "Searching $appLabel for $query.",
                actionSummary = "IN_APP_SEARCH:$pkg:$query",
            )
        }

        Log.d("GanaActionRouter", "Unsupported in-app search for pkg=$pkg ($appLabel), query='$query'")
        // Honest fallback: never silently redirect an in-app search to Google
        return ActionResult(
            succeeded = false,
            replyText = "I can see $appLabel is open, but it doesn't support direct in-app search yet. Say \"Search $query on Google\" if you want a web search.",
        )
    }

    private fun resolveAppLabel(packageName: String): String {
        return try {
            val appInfo = context.packageManager.getApplicationInfo(packageName, 0)
            context.packageManager.getApplicationLabel(appInfo).toString().ifBlank { packageName }
        } catch (_: Exception) {
            packageName
        }
    }

    private fun openAppDynamically(query: String): ActionResult {
        val normalized = InstalledAppsMatcher.normalize(query)

        // Special fallback for Calculator selector intent if OEM label differs
        if (normalized == "calculator" || normalized == "calc") {
            val selector = Intent.makeMainSelectorActivity(
                Intent.ACTION_MAIN,
                Intent.CATEGORY_APP_CALCULATOR,
            )
            if (startActivitySafely(selector)) {
                return ActionResult(true, "Opening Calculator.", actionSummary = "OPEN_APP:Calculator")
            }
        }

        return when (val match = appsMatcher.match(query)) {
            is AppMatchResult.Exact -> launchApp(match.app)
            is AppMatchResult.Ambiguous -> ActionResult(
                succeeded = false,
                replyText = buildClarificationPrompt(match.candidates),
                clarificationCandidates = match.candidates,
                shouldScheduleFollowUp = false,
            )
            AppMatchResult.NotFound -> {
                // Friendly browser fallback only for YouTube if the app itself isn't installed
                if (normalized == "youtube" || normalized == "you tube") {
                    val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com"))
                    if (startActivitySafely(webIntent)) {
                        return ActionResult(
                            true,
                            "Opening YouTube in your browser.",
                            actionSummary = "OPEN_WEB:YouTube",
                        )
                    }
                }
                ActionResult(
                    succeeded = false,
                    replyText = "I couldn't find $query on this phone.",
                )
            }
        }
    }

    private fun launchApp(app: LaunchableApp): ActionResult {
        val launch = context.packageManager.getLaunchIntentForPackage(app.packageName)
            ?: return ActionResult(false, "${app.label} isn't available to open right now.")
        return if (startActivitySafely(launch)) {
            ActionResult(true, "Opening ${app.label}.", actionSummary = "OPEN_APP:${app.label}")
        } else {
            ActionResult(false, "I couldn't open ${app.label}.")
        }
    }

    private fun closeApp(rawQuery: String): ActionResult {
        val query = rawQuery.trim()
        if (query.isBlank()) {
            return ActionResult(
                succeeded = false,
                replyText = "Which app would you like me to close?",
                shouldScheduleFollowUp = false,
            )
        }

        val monitor = com.ganaai.app.overlay.ForegroundGameMonitor(context)
        return when (val match = appsMatcher.match(query)) {
            is AppMatchResult.Exact -> {
                val targetApp = match.app
                if (!monitor.hasUsageAccess()) {
                    ActionResult(
                        succeeded = false,
                        replyText = "Enable Usage Access in Gana AI Permissions so I can check if ${targetApp.label} is currently open.",
                        shouldScheduleFollowUp = false,
                    )
                } else {
                    val activeContext = monitor.resolveActiveAppContext()
                    val activePkg = activeContext.packageName
                    if (activePkg == null || activePkg != targetApp.packageName) {
                        ActionResult(
                            succeeded = false,
                            replyText = "${targetApp.label} is not currently open.",
                            shouldScheduleFollowUp = false,
                        )
                    } else {
                        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                            addCategory(Intent.CATEGORY_HOME)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        try {
                            context.startActivity(homeIntent)
                            ActionResult(
                                succeeded = true,
                                // Android does not let one app force-stop another, and pressing Home
                                // only backgrounds it. Say what actually happened.
                                replyText = "Sent ${targetApp.label} to the background. Android doesn't let an app force-close another one.",
                                shouldScheduleFollowUp = false,
                            )
                        } catch (_: Exception) {
                            ActionResult(
                                succeeded = false,
                                replyText = "I couldn't leave ${targetApp.label} right now.",
                                shouldScheduleFollowUp = false,
                            )
                        }
                    }
                }
            }
            is AppMatchResult.Ambiguous -> ActionResult(
                succeeded = false,
                replyText = buildClarificationPrompt(match.candidates),
                clarificationCandidates = match.candidates,
                shouldScheduleFollowUp = false,
            )
            AppMatchResult.NotFound -> ActionResult(
                succeeded = false,
                replyText = "I couldn't find $query installed on this phone.",
                shouldScheduleFollowUp = false,
            )
        }
    }

    private fun handleWhatsAppMessage(rawContact: String, rawMessage: String): ActionResult {
        val contactQuery = rawContact.trim()
        val message = rawMessage.trim()
        val assistant = com.ganaai.app.communication.CommunicationAssistant(context)
        if (!assistant.hasReadContactsPermission()) {
            return ActionResult(
                succeeded = false,
                replyText = "Please allow Contacts permission in Gana AI Permissions so I can look up $contactQuery.",
                shouldScheduleFollowUp = false,
            )
        }
        if (!assistant.isWhatsAppInstalled()) {
            return ActionResult(
                succeeded = false,
                replyText = "WhatsApp isn't installed on this phone.",
                shouldScheduleFollowUp = false,
            )
        }
        val matches = assistant.findContactsByName(contactQuery)
        return when {
            matches.isEmpty() -> ActionResult(
                succeeded = false,
                replyText = "I couldn't find $contactQuery in your contacts.",
                shouldScheduleFollowUp = false,
            )
            matches.size > 1 -> ActionResult(
                succeeded = false,
                replyText = com.ganaai.app.communication.CommunicationHelpers.buildDisambiguationPrompt(matches),
                shouldScheduleFollowUp = false,
            )
            message.isBlank() -> ActionResult(
                succeeded = true,
                replyText = "What should I send to ${matches.first().displayName} on WhatsApp?",
                shouldScheduleFollowUp = false,
            )
            else -> assistant.openWhatsAppChat(matches.first(), message)
        }
    }

    private fun buildClarificationPrompt(candidates: List<LaunchableApp>): String {
        val names = candidates.take(3).map { it.label }
        val listText = when (names.size) {
            1 -> names[0]
            2 -> "${names[0]} or ${names[1]}"
            else -> names.dropLast(1).joinToString(", ") + ", or " + names.last()
        }
        return "I found similar apps: $listText. Which one should I open?"
    }

    private fun openSettings(): ActionResult {
        return if (startActivitySafely(Intent(Settings.ACTION_SETTINGS))) {
            ActionResult(true, "Opening Settings.", actionSummary = "OPEN_SETTINGS")
        } else {
            ActionResult(false, "I couldn't open Settings.")
        }
    }

    private fun tellCurrentTime(): ActionResult {
        val timeText = DateFormat.getTimeInstance(DateFormat.SHORT, Locale.getDefault())
            .format(Date())
        return ActionResult(true, "It's $timeText.", actionSummary = "TELL_TIME")
    }

    private fun tellTodayDate(): ActionResult {
        val dateText = SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.getDefault())
            .format(Date())
        return ActionResult(true, "Today is $dateText.", actionSummary = "TELL_DATE")
    }

    private fun startActivitySafely(intent: Intent): Boolean {
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
