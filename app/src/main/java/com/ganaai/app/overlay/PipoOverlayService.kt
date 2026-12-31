package com.ganaai.app.overlay

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.ganaai.app.GanaApplication
import com.ganaai.app.MainActivity
import com.ganaai.app.R
import com.ganaai.app.actions.DeviceActionExecutor
import com.ganaai.app.actions.LaunchableApp
import com.ganaai.app.actions.VoiceCommand
import com.ganaai.app.actions.VoiceCommandParser
import com.ganaai.app.communication.CommunicationAssistant
import com.ganaai.app.communication.CommunicationFlowController
import com.ganaai.app.communication.CommunicationStep
import com.ganaai.app.data.prefs.GanaPreferences
import com.ganaai.app.ui.components.PipoState
import com.ganaai.app.ui.theme.GanaAITheme
import com.ganaai.app.voice.ContinuousListeningController
import com.ganaai.app.voice.SpeechInputManager
import com.ganaai.app.voice.SpeechOutputManager
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * On-demand foreground overlay service displaying draggable Pipo over other apps.
 * Stage 4.1:
 * - Real-time partial speech transcription bubble while listening (never repeats command aloud).
 * - Dynamic opening of all installed launchable apps with multi-match clarification.
 * - After executing a command: waits 5 seconds -> asks "Can I help you with anything else?".
 * - Follow-up listening has a 10-second no-response auto-close timeout.
 * - YES listens again; NO closes floating Pipo; any direct command executes immediately.
 * - Zero Gemini API integration yet; stops mic when OFF, screen off, or a game opens.
 */
class PipoOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var layoutParams: WindowManager.LayoutParams
    private lateinit var speechInput: SpeechInputManager
    private lateinit var speechOutput: SpeechOutputManager
    private lateinit var actionExecutor: DeviceActionExecutor
    private lateinit var gameMonitor: ForegroundGameMonitor

    private var overlayView: ComposeView? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null
    private var snapAnimator: ValueAnimator? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var preferencesState by mutableStateOf(GanaPreferences())
    private var pipoState by mutableStateOf(PipoState.IDLE)
    private var isStandby by mutableStateOf(true)
    private var wordPulseCounter by mutableIntStateOf(0)
    private var statusText by mutableStateOf<String?>(null)
    private var isMenuOpen by mutableStateOf(false)
    private var isDockedLeft by mutableStateOf(false)
    private var isScreenInteractive by mutableStateOf(true)

    private var pendingClarificationCandidates: List<LaunchableApp> = emptyList()

    // Action the model asked the user to confirm. Held until the answer arrives, then
    // executed (yes) or dropped (no, standby, dismiss, new command).
    private var pendingAiAction: com.ganaai.app.ai.AiAction? = null
    private var consecutiveRecognitionFailures = 0
    private var isDismissing = false
    private var isMicFgsActive = false
    private var hasStartedForeground = false

    // Continuous listening controller (stays ON until manually turned OFF; no fixed timer)
    private val listeningController = ContinuousListeningController()
    private val communicationAssistant by lazy { CommunicationAssistant(this) }
    private val communicationController = CommunicationFlowController()
    private var isMicOn by mutableStateOf(false)
    private var activeConversationId: Long? = null

    private var lastBubbleY = 0
    private var touchSlop = 12
    private var isDragging = false
    private var longPressTriggered = false
    private var downRawX = 0f
    private var downRawY = 0f
    private var startParamX = 0
    private var startParamY = 0

    private var statusHideJob: Job? = null
    private var gameWatchJob: Job? = null
    private var speakingFallbackJob: Job? = null
    private var followUpDelayJob: Job? = null
    private var followUpTimeoutJob: Job? = null
    private var listenLaunchJob: Job? = null
    private var aiJob: Job? = null

    private val longPressRunnable = Runnable {
        if (!isDragging && !isMenuOpen) {
            longPressTriggered = true
            enterStandbyMode()
            updateMenuOpen(true)
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractive = false
                    enterStandbyMode()
                }
                Intent.ACTION_SCREEN_ON -> isScreenInteractive = true
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            PipoActivationState.isActivated = false
            PipoActivationState.requestTileUpdate(this)
            stopSelf()
            return
        }

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        touchSlop = ViewConfiguration.get(this).scaledTouchSlop

        speechInput = SpeechInputManager(this)
        speechOutput = SpeechOutputManager(this)
        actionExecutor = DeviceActionExecutor(this)
        gameMonitor = ForegroundGameMonitor(this)

        ensureNotificationChannel()
        startForegroundWithType(buildNotification(), includeMic = false)

        val app = application as GanaApplication
        serviceScope.launch {
            app.preferencesRepository.preferences.collectLatest { prefs ->
                preferencesState = prefs
                if (overlayView != null) {
                    clampAndUpdateLayout()
                }
            }
        }

        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        showOverlay()
        PipoActivationState.isActivated = true
        PipoActivationState.requestTileUpdate(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISMISS) {
            dismissAndStop()
            return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (overlayView != null) {
            clampAndUpdateLayout()
            if (preferencesState.pipoSnapToEdge && !isMenuOpen && statusText.isNullOrBlank()) {
                snapToNearestEdge(animate = false)
            }
        }
    }

    override fun onDestroy() {
        isDismissing = true
        mainHandler.removeCallbacks(longPressRunnable)
        snapAnimator?.cancel()
        snapAnimator = null
        stopVoiceAndSpeech()
        if (::speechInput.isInitialized) {
            speechInput.destroy()
        }
        if (::speechOutput.isInitialized) {
            speechOutput.shutdown()
        }
        serviceScope.cancel()

        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Exception) {
        }

        overlayView?.let { view ->
            try {
                windowManager.removeView(view)
            } catch (_: Exception) {
            }
        }
        overlayView = null

        lifecycleOwner?.onDestroy()
        lifecycleOwner = null

        PipoActivationState.isActivated = false
        PipoActivationState.requestTileUpdate(this)
        super.onDestroy()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showOverlay() {
        if (overlayView != null) return

        val bounds = computeSafeBounds()
        val bubblePx = dpToPx(preferencesState.pipoFloatingSizeDp) + dpToPx(8f)
        val initialX = (bounds.right - bubblePx).coerceAtLeast(bounds.left)
        val initialY = bounds.top + ((bounds.bottom - bounds.top) * 0.28f).roundToInt()
        lastBubbleY = initialY
        isDockedLeft = false

        val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX
            y = initialY
        }

        val owner = OverlayLifecycleOwner().also { it.onCreate() }
        lifecycleOwner = owner

        val view = ComposeView(this).apply {
            // Ensure tapping the Pipo bubble never triggers Android's default view click sound.
            isSoundEffectsEnabled = false
            isHapticFeedbackEnabled = false
            setViewTreeLifecycleOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                GanaAITheme {
                    FloatingPipoContent(
                        pipoSize = preferencesState.pipoFloatingSizeDp.dp,
                        pipoState = pipoState,
                        isStandby = isStandby,
                        idleAnimationEnabled = preferencesState.pipoIdleAnimationEnabled && isScreenInteractive && !isStandby,
                        wordPulseCounter = wordPulseCounter,
                        statusText = statusText,
                        isMenuOpen = isMenuOpen,
                        isDockedLeft = isDockedLeft,
                        isMicOn = isMicOn,
                        onVoiceAssistantClick = {
                            updateMenuOpen(false)
                            toggleVoiceListening()
                        },
                        onAskAboutScreenClick = {
                            updateMenuOpen(false)
                            enterStandbyMode()
                            val askIntent = com.ganaai.app.screen.AskScreenOverlayActivity.createIntent(
                                this@PipoOverlayService,
                            )
                            try {
                                startActivity(askIntent)
                            } catch (_: Exception) {
                                Toast.makeText(
                                    applicationContext,
                                    "Could not open Ask About Screen.",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                        onCancelMenuClick = {
                            updateMenuOpen(false)
                            enterStandbyMode()
                        },
                        onDismissPipoClick = { dismissAndStop() },
                        onDismissStatusClick = {
                            enterStandbyMode()
                        },
                    )
                }
            }

            setOnTouchListener { _, event ->
                handleTouchEvent(event)
            }
        }

        // Tapping the bubble is a UI gesture, not a confirmation: suppress the platform's
        // click sound so Pipo stays silent when the microphone is off.
        view.isSoundEffectsEnabled = false

        if (!Settings.canDrawOverlays(this)) {
            // Overlay permission can be revoked while the service starts. Adding the view
            // then throws BadTokenException, so check again right before the add.
            dismissAndStop()
            return
        }
        try {
            windowManager.addView(view, layoutParams)
            overlayView = view
        } catch (e: Exception) {
            android.util.Log.w("GanaOverlay", "Could not add the Pipo overlay view", e)
            dismissAndStop()
        }
    }

    private fun toggleVoiceListening() {
        val sessionActive = listeningController.isMicEnabled ||
            pipoState == PipoState.LISTENING ||
            pipoState == PipoState.THINKING ||
            speechInput.isListening ||
            listenLaunchJob?.isActive == true
        if (sessionActive) {
            enterStandbyMode()
            return
        }
        startNewListeningSession()
    }

    /**
     * Activates continuous listening until the user manually turns the microphone OFF,
     * says a stop/cancel phrase, turns Floating Pipo OFF, opens a game, or turns the screen off.
     * No 10s/20s automatic timer is used.
     */
    private fun startNewListeningSession() {
        if (isDismissing || !isScreenInteractive) return
        consecutiveRecognitionFailures = 0

        if (gameMonitor.isGameInForeground()) {
            dismissAndStop()
            return
        }

        val hasMicPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMicPermission) {
            showTemporaryStatus(getString(R.string.voice_mic_permission_needed), autoHideMs = 3200L, enterStandbyAfter = true)
            val mainIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra(MainActivity.EXTRA_OPEN_PERMISSIONS, true)
            }
            try {
                startActivity(mainIntent)
            } catch (_: Exception) {
            }
            return
        }

        if (!speechInput.isAvailable()) {
            showTemporaryStatus("Speech recognition isn't available on this phone.", autoHideMs = 3200L, enterStandbyAfter = true)
            return
        }

        // Cancel any lingering work before activating a fresh continuous session.
        cancelPendingVoiceWork(downgradeMicFgs = false, turnMicOff = false)
        val decision = listeningController.activate()
        isMicOn = true
        startVoiceListening(decision = decision, isFollowUp = false, startDelayMs = 0L)
    }

    private fun scheduleNextListeningCycle(delayMs: Long, isFollowUp: Boolean) {
        if (isDismissing || !isScreenInteractive || isMenuOpen || !listeningController.isMicEnabled) return
        val decision = listeningController.requestSilentRestart() ?: return
        startVoiceListening(decision = decision, isFollowUp = isFollowUp, startDelayMs = delayMs)
    }

    private fun startVoiceListening(
        decision: ContinuousListeningController.StartDecision,
        isFollowUp: Boolean,
        startDelayMs: Long = 0L,
    ) {
        if (isDismissing || !isScreenInteractive || !listeningController.isMicEnabled) return

        // Hide Pipo if a game is currently open (when Usage Access is granted)
        if (gameMonitor.isGameInForeground()) {
            dismissAndStop()
            return
        }

        // Preserve pending clarification list only during immediate follow-up
        val savedCandidates = if (isFollowUp) pendingClarificationCandidates else emptyList()
        listenLaunchJob?.cancel()
        listenLaunchJob = null
        pendingClarificationCandidates = savedCandidates

        // Was this a fresh activation from standby, or a continuation of a running session?
        val wasStandby = isStandby

        // Exit standby so listening state is active
        isStandby = false
        isMicOn = true
        startForegroundWithType(buildNotification(), includeMic = true)
        pipoState = PipoState.LISTENING

        // Show "Listening… say a command" only when the session actually starts from standby.
        // While continuous listening is running, later commands go straight to recognition.
        if (decision.showInitialPrompt && wasStandby) {
            setStatusBubble(getString(R.string.voice_listening_prompt))
        } else if (savedCandidates.isNotEmpty()) {
            setStatusBubble(getString(R.string.voice_clarify_prompt))
        } else {
            setStatusBubble(null)
        }

        startGameWatchWhileListening()

        val attemptToken = decision.token
        val launchRecognizer = {
            if (!isDismissing && isScreenInteractive && !isMenuOpen &&
                listeningController.isTokenCurrent(attemptToken) &&
                !listeningController.isSpeaking
            ) {
                speechInput.startOneShot(
                    onReady = {
                        listeningController.onSpeechReady(attemptToken)
                    },
                    onRmsChanged = { /* Reserved for mic waveform */ },
                    onPartialResult = { partial ->
                        if (listeningController.isTokenCurrent(attemptToken) && pipoState == PipoState.LISTENING) {
                            setStatusBubble(partial)
                        }
                    },
                    onResult = { spokenText ->
                        if (!listeningController.onCommandResult(attemptToken)) return@startOneShot
                        stopGameWatch()
                        // Show recognized words briefly in bubble, NEVER echo aloud.
                        setStatusBubble(spokenText)
                        handleSpokenCommand(spokenText, isFollowUp = isFollowUp)
                    },
                    onError = { errorMsg ->
                        stopGameWatch()
                        if (errorMsg.contains("permission", ignoreCase = true)) {
                            enterStandbyMode()
                            showTemporaryStatus(errorMsg, autoHideMs = 3200L, enterStandbyAfter = true)
                            return@startOneShot
                        }

                        val isBusyOrAudio = errorMsg.contains("busy", ignoreCase = true) ||
                            errorMsg.contains("audio", ignoreCase = true) ||
                            errorMsg.contains("service", ignoreCase = true)

                        when (val retry = listeningController.onRecoverableError(attemptToken, isBusyOrAudio)) {
                            ContinuousListeningController.RetryDecision.Stop -> {
                                // Mic was turned OFF or TTS started — stop retries immediately.
                                return@startOneShot
                            }
                            is ContinuousListeningController.RetryDecision.RetryAfter -> {
                                consecutiveRecognitionFailures++
                                if (consecutiveRecognitionFailures > MAX_CONSECUTIVE_RECOGNITION_FAILURES) {
                                    // The recognizer has failed repeatedly: stop the loop instead of
                                    // keeping the microphone service alive forever.
                                    consecutiveRecognitionFailures = 0
                                    stopGameWatch()
                                    setStatusBubble(null)
                                    enterStandbyMode()
                                    showTemporaryStatus(
                                        "Speech recognition keeps failing. Tap Pipo to try again.",
                                        autoHideMs = 3200L,
                                    )
                                    return@startOneShot
                                }
                                // Silently wait with adaptive backoff, then restart recognition.
                                if (listeningController.isMicEnabled && !listeningController.isSpeaking) {
                                    setStatusBubble(null)
                                    listenLaunchJob?.cancel()
                                    listenLaunchJob = serviceScope.launch {
                                        delay(retry.delayMs)
                                        listenLaunchJob = null
                                        if (listeningController.beginRetryExecution(retry.token)) {
                                            startVoiceListening(
                                                decision = ContinuousListeningController.StartDecision(
                                                    token = retry.token,
                                                    showInitialPrompt = false,
                                                ),
                                                isFollowUp = true,
                                                startDelayMs = 0L,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    },
                )
            }
        }

        if (startDelayMs > 0L) {
            listenLaunchJob = serviceScope.launch {
                delay(startDelayMs)
                listenLaunchJob = null
                launchRecognizer()
            }
        } else {
            launchRecognizer()
        }
    }

    private fun handleSpokenCommand(spokenText: String, isFollowUp: Boolean) {
        if (isDismissing) return
        // A command was understood, so the retry budget starts again.
        consecutiveRecognitionFailures = 0
        if (gameMonitor.isGameInForeground()) {
            dismissAndStop()
            return
        }

        // Multi-turn Pipo Communication Assistant flow (disambiguation, message dictation, confirmation)
        if (communicationController.isActive) {
            val step = communicationController.handleReply(spokenText)
            if (step !is CommunicationStep.NotHandled) {
                handleCommunicationStep(spokenText, step)
                return
            }
        }

        val candidates = pendingClarificationCandidates
        pendingClarificationCandidates = emptyList()

        // If awaiting clarification among similar apps, check candidates first
        if (candidates.isNotEmpty()) {
            val clarified = actionExecutor.tryOpenFromCandidates(spokenText, candidates)
            if (clarified != null) {
                executeResult(spokenText, clarified)
                return
            }
        }

        val activeContext = gameMonitor.resolveActiveAppContext()
        val activePackage = activeContext.packageName?.takeIf { it != packageName }
        android.util.Log.d(
            "GanaActionRouter",
            "Overlay command='$spokenText' activePkg=$activePackage label=${activeContext.displayName} " +
                "home=${activeContext.isHomeScreen} source=${activeContext.source}",
        )
        val localCmd = VoiceCommandParser.parse(
            rawText = spokenText,
            isFollowUp = isFollowUp,
            activeAppPackage = activePackage,
            preferActiveAppSearch = true,
        )
        when (localCmd) {
            VoiceCommand.ConfirmYes -> {
                val pending = pendingAiAction
                if (pending != null) {
                    // The user just approved the action the model asked about: run it now
                    // instead of dropping it and restarting listening.
                    pendingAiAction = null
                    val result = actionExecutor.executeAiActions(
                        actions = listOf(pending),
                        defaultReply = "Done.",
                        skipConfirmation = true,
                    )
                    executeResult(spokenText, result)
                    return
                }
                scheduleNextListeningCycle(delayMs = RESTART_SETTLE_DELAY_MS, isFollowUp = true)
                return
            }
            VoiceCommand.ConfirmNo -> {
                // IMPORTANT: Saying "No" enters static standby — never closes/removes Pipo!
                pendingAiAction = null
                enterStandbyMode()
                return
            }
            VoiceCommand.PowerOff -> {
                // Invoke the exact same OFF action as the existing Power / Standby button.
                dismissAndStop()
                return
            }
            is VoiceCommand.SendWhatsAppMessage -> {
                startWhatsAppFlow(
                    spokenText = spokenText,
                    contactQuery = localCmd.contactQuery,
                    initialMessage = localCmd.message,
                )
                return
            }
            is VoiceCommand.CallContact -> {
                if (!communicationAssistant.hasReadContactsPermission()) {
                    executeResult(
                        spokenText,
                        com.ganaai.app.actions.ActionResult(
                            succeeded = false,
                            replyText = "Please allow Contacts permission in Gana AI Permissions so I can look up ${localCmd.contactQuery}.",
                            shouldScheduleFollowUp = false,
                        ),
                    )
                    return
                }
                val matches = communicationAssistant.findContactsByName(localCmd.contactQuery)
                val step = communicationController.startCallWithMatches(
                    query = localCmd.contactQuery,
                    matches = matches,
                )
                handleCommunicationStep(spokenText, step)
                return
            }
            !is VoiceCommand.Unsupported -> {
                // Instant local execution (open app, web/YouTube search, compound, time, date)
                val result = actionExecutor.execute(localCmd)
                executeResult(spokenText, result)
                return
            }
            else -> Unit
        }

        // General natural-language question or complex instruction -> Gemini AI
        pipoState = PipoState.THINKING
        setStatusBubble("Thinking…")
        aiJob?.cancel()
        aiJob = serviceScope.launch {
            val app = application as GanaApplication
            val convId = ensureOverlayConversation(app, spokenText)
            val recentTurns = convId?.let { app.chatRepository.getRecentTurns(it, limit = 8) } ?: emptyList()

            val aiResponse = app.assistantEngine.process(
                userText = spokenText,
                history = recentTurns,
                isFollowUp = isFollowUp,
            )

            if (isDismissing || isStandby || !listeningController.isMicEnabled) return@launch

            val waAction = aiResponse.actions.firstOrNull {
                it.type == com.ganaai.app.ai.AiActionType.WHATSAPP_MESSAGE
            }
            if (waAction != null) {
                startWhatsAppFlow(
                    spokenText = spokenText,
                    contactQuery = waAction.target,
                    initialMessage = waAction.query.takeIf { it.isNotBlank() },
                )
                return@launch
            }

            // "Search X" said while an app that supports search is open stays in that app,
            // instead of the model's WEB_SEARCH opening Google.
            val webSearchAction = aiResponse.actions.firstOrNull {
                it.type == com.ganaai.app.ai.AiActionType.WEB_SEARCH
            }
            if (webSearchAction != null) {
                val inApp = actionExecutor.searchInActiveAppOrNull(webSearchAction.query, activePackage)
                if (inApp != null) {
                    executeResult(spokenText, inApp, existingConvId = convId)
                    return@launch
                }
            }

            val result = actionExecutor.executeAiActions(aiResponse.actions, aiResponse.displayText)
            executeResult(spokenText, result, existingConvId = convId)
        }
    }

    private fun startWhatsAppFlow(
        spokenText: String,
        contactQuery: String,
        initialMessage: String?,
    ) {
        if (!communicationAssistant.hasReadContactsPermission()) {
            executeResult(
                spokenText,
                com.ganaai.app.actions.ActionResult(
                    succeeded = false,
                    replyText = "Please allow Contacts permission in Gana AI Permissions so I can look up $contactQuery.",
                    shouldScheduleFollowUp = false,
                ),
            )
            return
        }
        if (!communicationAssistant.isWhatsAppInstalled()) {
            executeResult(
                spokenText,
                com.ganaai.app.actions.ActionResult(
                    succeeded = false,
                    replyText = "WhatsApp isn't installed on this phone.",
                    shouldScheduleFollowUp = false,
                ),
            )
            return
        }
        val matches = communicationAssistant.findContactsByName(contactQuery)
        val step = communicationController.startWhatsAppWithMatches(
            query = contactQuery,
            matches = matches,
            initialMessage = initialMessage,
        )
        handleCommunicationStep(spokenText, step)
    }

    private fun handleCommunicationStep(spokenText: String, step: CommunicationStep) {
        when (step) {
            is CommunicationStep.Ask -> executeResult(
                userText = spokenText,
                result = com.ganaai.app.actions.ActionResult(
                    succeeded = true,
                    replyText = step.promptText,
                    shouldScheduleFollowUp = false,
                ),
            )
            is CommunicationStep.ExecuteWhatsApp -> {
                val result = communicationAssistant.openWhatsAppChat(
                    contact = step.contact,
                    message = step.message,
                )
                executeResult(userText = spokenText, result = result)
            }
            is CommunicationStep.ExecuteCall -> {
                val result = communicationAssistant.initiateCall(step.contact)
                executeResult(userText = spokenText, result = result)
            }
            is CommunicationStep.Canceled -> executeResult(
                userText = spokenText,
                result = com.ganaai.app.actions.ActionResult(
                    succeeded = true,
                    replyText = step.replyText,
                    shouldScheduleFollowUp = false,
                ),
            )
            CommunicationStep.NotHandled -> Unit
        }
    }

    private suspend fun ensureOverlayConversation(app: GanaApplication, firstMessage: String): Long? {
        activeConversationId?.let { return it }
        return try {
            val title = firstMessage.trim().take(40).ifBlank { "Voice chat" }
            val id = app.chatRepository.createConversation(title)
            activeConversationId = id
            id
        } catch (_: Exception) {
            null
        }
    }

    private fun saveExchangeAsync(
        userText: String,
        replyText: String,
        actionSummary: String?,
        existingConvId: Long?,
    ) {
        serviceScope.launch {
            try {
                val app = application as GanaApplication
                val convId = existingConvId ?: ensureOverlayConversation(app, userText) ?: return@launch
                app.chatRepository.addMessage(convId, role = "user", content = userText)
                if (replyText.isNotBlank()) {
                    app.chatRepository.addMessage(
                        convId,
                        role = "assistant",
                        content = replyText,
                        actionSummary = actionSummary,
                    )
                }
            } catch (_: Exception) {
                // Database errors never crash the overlay
            }
        }
    }

    private fun executeResult(
        userText: String,
        result: com.ganaai.app.actions.ActionResult,
        existingConvId: Long? = null,
    ) {
        saveExchangeAsync(
            userText = userText,
            replyText = result.replyText,
            actionSummary = result.actionSummary,
            existingConvId = existingConvId,
        )

        if (result.clarificationCandidates.isNotEmpty()) {
            pendingClarificationCandidates = result.clarificationCandidates
        }
        // A result that carries no pending action clears any earlier one.
        pendingAiAction = result.pendingConfirmationAction

        speakReply(
            replyText = result.replyText,
            onAfterSpeaking = {
                val next = listeningController.onTtsFinished()
                if (next != null && !isDismissing && isScreenInteractive && !isMenuOpen) {
                    startVoiceListening(
                        decision = next,
                        isFollowUp = true,
                        startDelayMs = POST_TTS_SETTLE_DELAY_MS,
                    )
                }
            },
        )
    }

    private fun cancelFollowUpTimeout() {
        followUpTimeoutJob?.cancel()
        followUpTimeoutJob = null
    }

    private fun speakReply(
        replyText: String,
        onAfterSpeaking: () -> Unit,
    ) {
        speakingFallbackJob?.cancel()
        statusHideJob?.cancel()

        if (replyText.isBlank()) {
            pipoState = PipoState.IDLE
            onAfterSpeaking()
            return
        }

        // Stop recognition while Pipo speaks so Pipo never recognizes its own voice.
        listeningController.onTtsStarted()
        if (::speechInput.isInitialized) {
            speechInput.stop()
        }

        isStandby = false
        pipoState = PipoState.SPEAKING
        setStatusBubble(replyText)

        var finished = false
        val finishSpeaking = {
            if (!finished) {
                finished = true
                speakingFallbackJob?.cancel()
                speakingFallbackJob = null
                if (!isDismissing && pipoState == PipoState.SPEAKING) {
                    pipoState = PipoState.IDLE
                    onAfterSpeaking()
                }
            }
        }

        val started = speechOutput.speak(
            text = replyText,
            speechRate = preferencesState.voiceSpeechRate,
            pitch = preferencesState.voicePitch,
            muted = preferencesState.voiceMuted,
            onStart = {},
            onWordPulse = { wordPulseCounter++ },
            onFinished = finishSpeaking,
        )

        val fallbackMs = (replyText.length * 62L).coerceIn(2200L, 6500L)
        speakingFallbackJob = serviceScope.launch {
            delay(if (started) fallbackMs + 1500L else fallbackMs)
            finishSpeaking()
        }
    }

    private fun startGameWatchWhileListening() {
        stopGameWatch()
        if (!gameMonitor.hasUsageAccess()) return
        gameWatchJob = serviceScope.launch {
            while (pipoState == PipoState.LISTENING) {
                delay(1200L)
                if (gameMonitor.isGameInForeground()) {
                    dismissAndStop()
                    break
                }
            }
        }
    }

    private fun stopGameWatch() {
        gameWatchJob?.cancel()
        gameWatchJob = null
    }

    /**
     * Enters static standby mode:
     * - Keeps floating Pipo visible & draggable as a static image.
     * - Turns OFF microphone, stops speech recognition, stops TTS, cancels all jobs,
     *   and stops all animations to save battery.
     */
    private fun enterStandbyMode() {
        stopVoiceAndSpeech()
        isStandby = true
    }

    private fun stopVoiceAndSpeech() {
        cancelPendingVoiceWork(downgradeMicFgs = true, turnMicOff = true)
        if (pipoState != PipoState.IDLE) {
            pipoState = PipoState.IDLE
        }
        setStatusBubble(null)
    }

    private fun cancelPendingVoiceWork(
        downgradeMicFgs: Boolean,
        turnMicOff: Boolean = true,
    ) {
        listenLaunchJob?.cancel()
        listenLaunchJob = null
        aiJob?.cancel()
        aiJob = null
        followUpDelayJob?.cancel()
        followUpDelayJob = null
        cancelFollowUpTimeout()
        stopGameWatch()
        statusHideJob?.cancel()
        statusHideJob = null
        speakingFallbackJob?.cancel()
        speakingFallbackJob = null
        pendingClarificationCandidates = emptyList()
        if (turnMicOff) {
            communicationController.reset()
            listeningController.turnOff()
            isMicOn = false
            activeConversationId = null
        }
        if (::speechInput.isInitialized && speechInput.isListening) {
            speechInput.stop()
        }
        if (::speechOutput.isInitialized) {
            speechOutput.stop()
        }
        if (downgradeMicFgs) {
            startForegroundWithType(buildNotification(), includeMic = false)
        }
    }

    private fun showTemporaryStatus(
        text: String,
        autoHideMs: Long,
        enterStandbyAfter: Boolean = false,
    ) {
        statusHideJob?.cancel()
        setStatusBubble(text)
        scheduleStatusHide(autoHideMs, enterStandbyAfter = enterStandbyAfter)
    }

    private fun scheduleStatusHide(
        delayMs: Long,
        enterStandbyAfter: Boolean = false,
    ) {
        statusHideJob?.cancel()
        statusHideJob = serviceScope.launch {
            delay(delayMs)
            if (pipoState == PipoState.IDLE) {
                if (enterStandbyAfter) {
                    enterStandbyMode()
                } else {
                    setStatusBubble(null)
                }
            }
        }
    }

    private fun setStatusBubble(text: String?) {
        val wasShowing = !statusText.isNullOrBlank()
        val willShow = !text.isNullOrBlank()
        statusText = text
        if (overlayView != null && wasShowing != willShow && !isMenuOpen) {
            positionOverlayForExpandedWidth(expanded = willShow, expandedPx = dpToPx(STATUS_BUBBLE_RESERVE_DP))
        }
    }

    private fun handleTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_OUTSIDE -> {
                if (isMenuOpen) {
                    updateMenuOpen(false)
                }
                return false
            }

            MotionEvent.ACTION_DOWN -> {
                if (isMenuOpen) {
                    return false
                }
                snapAnimator?.cancel()
                isDragging = false
                longPressTriggered = false
                downRawX = event.rawX
                downRawY = event.rawY
                startParamX = layoutParams.x
                startParamY = layoutParams.y
                mainHandler.postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (isMenuOpen) return false
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!isDragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                    isDragging = true
                    mainHandler.removeCallbacks(longPressRunnable)
                }
                if (isDragging) {
                    val bounds = computeSafeBounds()
                    val bubblePx = dpToPx(preferencesState.pipoFloatingSizeDp) + dpToPx(8f)
                    val extraW = if (!statusText.isNullOrBlank()) dpToPx(STATUS_BUBBLE_RESERVE_DP) else 0
                    val maxX = (bounds.right - (bubblePx + extraW)).coerceAtLeast(bounds.left)
                    layoutParams.x = (startParamX + dx).roundToInt().coerceIn(bounds.left, maxX)
                    layoutParams.y = (startParamY + dy).roundToInt().coerceIn(bounds.top, (bounds.bottom - bubblePx).coerceAtLeast(bounds.top))
                    lastBubbleY = layoutParams.y
                    updateOverlayLayout()
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                mainHandler.removeCallbacks(longPressRunnable)
                if (isMenuOpen) return false
                if (longPressTriggered) {
                    longPressTriggered = false
                    return true
                }
                if (isDragging) {
                    isDragging = false
                    if (preferencesState.pipoSnapToEdge) {
                        snapToNearestEdge(animate = true)
                    } else {
                        updateDockedSideFromPosition()
                    }
                } else {
                    toggleVoiceListening()
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                mainHandler.removeCallbacks(longPressRunnable)
                isDragging = false
                longPressTriggered = false
                return false
            }
        }
        return false
    }

    private fun updateMenuOpen(open: Boolean) {
        if (isMenuOpen == open) return
        snapAnimator?.cancel()
        if (open) {
            setStatusBubble(null)
            updateDockedSideFromPosition()
            lastBubbleY = layoutParams.y
            isMenuOpen = true
            positionOverlayForExpandedWidth(expanded = true, expandedPx = dpToPx(156f))
        } else {
            isMenuOpen = false
            positionOverlayForExpandedWidth(expanded = false, expandedPx = 0)
        }
    }

    private fun positionOverlayForExpandedWidth(expanded: Boolean, expandedPx: Int) {
        val bounds = computeSafeBounds()
        val bubblePx = dpToPx(preferencesState.pipoFloatingSizeDp) + dpToPx(8f)
        if (expanded) {
            val totalWidth = bubblePx + expandedPx
            layoutParams.x = if (isDockedLeft) {
                bounds.left
            } else {
                (bounds.right - totalWidth).coerceAtLeast(bounds.left)
            }
            val heightReserve = if (isMenuOpen) dpToPx(308f) else bubblePx
            val targetY = if (isMenuOpen) {
                lastBubbleY - (heightReserve - bubblePx) / 2
            } else {
                lastBubbleY
            }
            layoutParams.y = targetY.coerceIn(bounds.top, (bounds.bottom - heightReserve).coerceAtLeast(bounds.top))
        } else {
            layoutParams.x = if (isDockedLeft) {
                bounds.left
            } else {
                (bounds.right - bubblePx).coerceAtLeast(bounds.left)
            }
            layoutParams.y = lastBubbleY.coerceIn(bounds.top, (bounds.bottom - bubblePx).coerceAtLeast(bounds.top))
        }
        updateOverlayLayout()
    }

    private fun updateDockedSideFromPosition() {
        val bounds = computeSafeBounds()
        val bubblePx = dpToPx(preferencesState.pipoFloatingSizeDp) + dpToPx(8f)
        val centerX = layoutParams.x + bubblePx / 2
        val screenMidX = (bounds.left + bounds.right) / 2
        isDockedLeft = centerX < screenMidX
    }

    private fun snapToNearestEdge(animate: Boolean) {
        val bounds = computeSafeBounds()
        val bubblePx = dpToPx(preferencesState.pipoFloatingSizeDp) + dpToPx(8f)
        val extraW = if (!statusText.isNullOrBlank()) dpToPx(STATUS_BUBBLE_RESERVE_DP) else 0
        val maxX = (bounds.right - (bubblePx + extraW)).coerceAtLeast(bounds.left)
        val targetX = if (layoutParams.x + bubblePx / 2 < (bounds.left + bounds.right) / 2) {
            isDockedLeft = true
            bounds.left
        } else {
            isDockedLeft = false
            maxX
        }

        if (!animate || layoutParams.x == targetX) {
            layoutParams.x = targetX
            updateOverlayLayout()
            return
        }

        snapAnimator?.cancel()
        snapAnimator = ValueAnimator.ofInt(layoutParams.x, targetX).apply {
            duration = 220L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                layoutParams.x = anim.animatedValue as Int
                updateOverlayLayout()
            }
            start()
        }
    }

    private fun clampAndUpdateLayout() {
        val bounds = computeSafeBounds()
        val bubblePx = dpToPx(preferencesState.pipoFloatingSizeDp) + dpToPx(8f)
        val widthPx = when {
            isMenuOpen -> bubblePx + dpToPx(156f)
            !statusText.isNullOrBlank() -> bubblePx + dpToPx(STATUS_BUBBLE_RESERVE_DP)
            else -> bubblePx
        }
        val heightPx = if (isMenuOpen) dpToPx(308f) else bubblePx
        layoutParams.x = layoutParams.x.coerceIn(bounds.left, (bounds.right - widthPx).coerceAtLeast(bounds.left))
        layoutParams.y = layoutParams.y.coerceIn(bounds.top, (bounds.bottom - heightPx).coerceAtLeast(bounds.top))
        updateOverlayLayout()
    }

    private fun updateOverlayLayout() {
        val view = overlayView ?: return
        try {
            windowManager.updateViewLayout(view, layoutParams)
        } catch (_: Exception) {
        }
    }

    private fun dismissAndStop() {
        if (isDismissing) return
        isDismissing = true
        stopVoiceAndSpeech()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private data class SafeBounds(val left: Int, val top: Int, val right: Int, val bottom: Int)

    private fun computeSafeBounds(): SafeBounds {
        val edgePad = dpToPx(8f)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            SafeBounds(
                left = insets.left + edgePad,
                top = insets.top + edgePad,
                right = metrics.bounds.width() - insets.right - edgePad,
                bottom = metrics.bounds.height() - insets.bottom - edgePad,
            )
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getMetrics(dm)
            val statusBarH = getSystemBarHeight("status_bar_height")
            val navBarH = getSystemBarHeight("navigation_bar_height")
            SafeBounds(
                left = edgePad,
                top = statusBarH + edgePad,
                right = dm.widthPixels - edgePad,
                bottom = dm.heightPixels - navBarH - edgePad,
            )
        }
    }

    @SuppressLint("InternalInsetResource", "DiscouragedApi")
    private fun getSystemBarHeight(name: String): Int {
        val resId = resources.getIdentifier(name, "dimen", "android")
        return if (resId > 0) resources.getDimensionPixelSize(resId) else 0
    }

    private fun dpToPx(dp: Float): Int = (dp * resources.displayMetrics.density).roundToInt()

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.overlay_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.overlay_channel_description)
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val dismissIntent = Intent(this, PipoOverlayService::class.java).apply {
            action = ACTION_DISMISS
        }
        val dismissPendingIntent = PendingIntent.getService(
            this,
            REQUEST_CODE_DISMISS,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_pipo_tile)
            .setContentTitle(getString(R.string.overlay_notification_title))
            .setContentText(getString(R.string.overlay_notification_text))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .addAction(
                R.drawable.ic_pipo_tile,
                getString(R.string.overlay_action_dismiss),
                dismissPendingIntent,
            )
            .build()
    }

    private fun startForegroundWithType(notification: Notification, includeMic: Boolean) {
        if (hasStartedForeground && isMicFgsActive == includeMic) {
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val fgsType = if (includeMic) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
            try {
                startForeground(NOTIFICATION_ID, notification, fgsType)
                hasStartedForeground = true
                isMicFgsActive = includeMic
            } catch (e: SecurityException) {
                // The microphone type was refused (usually a missing runtime permission).
                // Keep the overlay alive as specialUse, but leave a trace instead of failing silently.
                android.util.Log.w(
                    "GanaOverlay",
                    "Foreground service type microphone was refused; continuing without it",
                    e,
                )
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
                hasStartedForeground = true
                isMicFgsActive = false
            }
        } else {
            startForeground(NOTIFICATION_ID, notification)
            hasStartedForeground = true
            isMicFgsActive = includeMic
        }
    }

    companion object {
        const val ACTION_DISMISS = "com.ganaai.app.action.DISMISS_PIPO"
        private const val CHANNEL_ID = "pipo_overlay_channel"
        private const val NOTIFICATION_ID = 3001
        private const val REQUEST_CODE_DISMISS = 3002
        private const val RESTART_SETTLE_DELAY_MS = 280L
        // FloatingPipoContent caps the status bubble at 236 dp and adds 10 dp of spacing and
        // 4 dp of padding, so a 232 dp reserve clipped its right edge against the screen.
        private const val STATUS_BUBBLE_RESERVE_DP = 250f
        private const val MAX_CONSECUTIVE_RECOGNITION_FAILURES = 6
        private const val POST_TTS_SETTLE_DELAY_MS = 380L

        fun start(context: Context) {
            val intent = Intent(context, PipoOverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            // stopService never starts the service, so asking a stopped overlay to stop can no
            // longer create it for a frame (the bubble used to flash on screen). All teardown
            // happens in onDestroy, which the system calls for stopService.
            runCatching { context.stopService(Intent(context, PipoOverlayService::class.java)) }
        }
    }
}
