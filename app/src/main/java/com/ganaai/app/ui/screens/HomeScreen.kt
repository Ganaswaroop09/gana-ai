package com.ganaai.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.ScreenshotMonitor
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ganaai.app.R
import com.ganaai.app.actions.DeviceActionExecutor
import com.ganaai.app.ai.GanaAssistantEngine
import com.ganaai.app.data.db.MessageEntity
import com.ganaai.app.data.prefs.GanaPreferences
import com.ganaai.app.data.repository.ChatRepository
import com.ganaai.app.overlay.PipoActivationState
import com.ganaai.app.overlay.PipoOverlayService
import com.ganaai.app.ui.components.MessagePlaybackBar
import com.ganaai.app.ui.components.MessageSpeakerButton
import com.ganaai.app.ui.components.MicrophoneButton
import com.ganaai.app.ui.components.PermissionStatusHelper
import com.ganaai.app.ui.components.PipoMascot
import com.ganaai.app.ui.components.PipoState
import com.ganaai.app.ui.theme.BeakOrangeDeep
import com.ganaai.app.ui.theme.CheekBlush
import com.ganaai.app.ui.theme.CreamBottom
import com.ganaai.app.ui.theme.DuckYellow
import com.ganaai.app.ui.theme.HelmetBlue
import com.ganaai.app.ui.theme.HelmetBlueDark
import com.ganaai.app.ui.theme.HelmetBlueSoft
import com.ganaai.app.ui.theme.InkNavy
import com.ganaai.app.ui.theme.SkyMid
import com.ganaai.app.ui.theme.SkyTop
import com.ganaai.app.ui.theme.SlateMuted
import com.ganaai.app.ui.theme.SoftDivider
import com.ganaai.app.ui.theme.SurfaceWhite
import com.ganaai.app.voice.GeminiVoicePlayer
import com.ganaai.app.voice.SpeechInputManager
import com.ganaai.app.voice.VoicePlaybackStatus
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Gana AI Home Screen inside the main dashboard shell.
 * Connects Pipo mascot, real microphone recognition, Gemini AI brain,
 * safe Android action execution, both spoken (TTS) and written responses,
 * mute/unmute toggle, and Room conversation persistence.
 */
@Composable
fun HomeScreen(
    preferences: GanaPreferences,
    activeConversationId: Long?,
    messages: List<MessageEntity>,
    chatRepository: ChatRepository,
    assistantEngine: GanaAssistantEngine,
    onConversationChanged: (Long) -> Unit,
    onSetVoiceMuted: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onCreateNewConversation: () -> Unit,
    onOpenAskAboutScreen: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var pipoState by remember { mutableStateOf(PipoState.IDLE) }
    var wordPulseCounter by remember { mutableIntStateOf(0) }
    var showOverlayPermissionDialog by remember { mutableStateOf(false) }
    var pendingEnableAfterSettings by remember { mutableStateOf(false) }

    var inputText by remember { mutableStateOf("") }
    var liveTranscript by remember { mutableStateOf("") }
    var statusError by remember { mutableStateOf<String?>(null) }
    var processingJob by remember { mutableStateOf<Job?>(null) }

    // Real-time sync with Quick Settings tile & PipoOverlayService
    val isFloatingPipoOn by PipoActivationState.isActivatedFlow.collectAsStateWithLifecycle()

    val speechInput = remember(context) { SpeechInputManager(context) }
    val voicePlayer = remember(context) { GeminiVoicePlayer(context) }
    val playbackState by voicePlayer.state.collectAsStateWithLifecycle()
    val actionExecutor = remember(context) { DeviceActionExecutor(context) }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    LaunchedEffect(playbackState.status) {
        when (playbackState.status) {
            VoicePlaybackStatus.PLAYING -> {
                pipoState = PipoState.SPEAKING
                wordPulseCounter++
            }
            VoicePlaybackStatus.IDLE,
            VoicePlaybackStatus.PAUSED,
            VoicePlaybackStatus.ERROR,
            -> {
                if (pipoState == PipoState.SPEAKING) {
                    pipoState = PipoState.IDLE
                }
            }
            VoicePlaybackStatus.LOADING -> Unit
        }
    }

    LaunchedEffect(preferences.voiceMuted) {
        if (preferences.voiceMuted) {
            voicePlayer.stop()
            if (pipoState == PipoState.SPEAKING) {
                pipoState = PipoState.IDLE
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                PipoActivationState.requestTileUpdate(context)
                if (pendingEnableAfterSettings) {
                    pendingEnableAfterSettings = false
                    if (Settings.canDrawOverlays(context)) {
                        PipoOverlayService.start(context)
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(speechInput, voicePlayer) {
        onDispose {
            processingJob?.cancel()
            speechInput.destroy()
            voicePlayer.release()
        }
    }

    fun submitQuery(rawQuery: String) {
        val query = rawQuery.trim()
        if (query.isBlank()) return

        speechInput.stop()
        voicePlayer.stop()
        liveTranscript = ""
        statusError = null
        inputText = ""
        pipoState = PipoState.THINKING

        processingJob?.cancel()
        processingJob = scope.launch {
            try {
                val convId = activeConversationId ?: run {
                    val title = query.take(40).ifBlank { "New chat" }
                    val newId = chatRepository.createConversation(title)
                    onConversationChanged(newId)
                    newId
                }

                val recentTurns = chatRepository.getRecentTurns(convId, limit = 16)
                chatRepository.addMessage(convId, role = "user", content = query)

                val aiResponse = assistantEngine.process(
                    userText = query,
                    history = recentTurns,
                    isFollowUp = false,
                    isChatMode = true,
                )

                val actionResult = actionExecutor.executeAiActions(
                    actions = aiResponse.actions,
                    defaultReply = aiResponse.displayText,
                )

                val finalReply = actionResult.replyText.ifBlank { aiResponse.displayText }
                val assistantMessageId = chatRepository.addMessage(
                    conversationId = convId,
                    role = "assistant",
                    content = finalReply,
                    actionSummary = actionResult.actionSummary,
                )

                if (aiResponse.errorMessage != null && !aiResponse.isOfflineFallback) {
                    statusError = aiResponse.errorMessage
                }

                pipoState = PipoState.IDLE
                if (preferences.autoPlayVoice && !preferences.voiceMuted && finalReply.isNotBlank()) {
                    voicePlayer.play(assistantMessageId, finalReply)
                }
            } catch (_: Exception) {
                statusError = "Something went wrong. Please try again."
                pipoState = PipoState.IDLE
            }
        }
    }

    fun startMicListen() {
        voicePlayer.stop()
        statusError = null
        liveTranscript = ""
        pipoState = PipoState.LISTENING
        speechInput.startOneShot(
            onReady = {
                if (pipoState == PipoState.LISTENING) {
                    liveTranscript = "Listening…"
                }
            },
            onRmsChanged = { },
            onPartialResult = { partial ->
                if (pipoState == PipoState.LISTENING) {
                    liveTranscript = partial
                }
            },
            onResult = { spoken ->
                liveTranscript = ""
                submitQuery(spoken)
            },
            onError = { err ->
                liveTranscript = ""
                statusError = err
                pipoState = PipoState.IDLE
            },
        )
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            startMicListen()
        } else {
            statusError = context.getString(R.string.voice_mic_permission_needed)
            pipoState = PipoState.IDLE
        }
    }

    fun onMicClicked() {
        if (pipoState == PipoState.LISTENING || speechInput.isListening) {
            speechInput.stop()
            liveTranscript = ""
            pipoState = PipoState.IDLE
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            startMicListen()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun onToggleFloatingPipo(enabled: Boolean) {
        if (enabled) {
            if (!Settings.canDrawOverlays(context)) {
                showOverlayPermissionDialog = true
            } else {
                PipoOverlayService.start(context)
            }
        } else {
            PipoOverlayService.stop(context)
        }
    }

    val isMicListening = pipoState == PipoState.LISTENING

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(SkyTop, SkyMid, CreamBottom),
                ),
            ),
    ) {
        GanaAmbientBackground()

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp),
        ) {
            // Top bar: New chat icon (left) + Centered "Gana AI" + Settings icon (right)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 6.dp),
            ) {
                IconButton(
                    onClick = {
                        speechInput.stop()
                        voicePlayer.stop()
                        statusError = null
                        liveTranscript = ""
                        pipoState = PipoState.IDLE
                        onCreateNewConversation()
                    },
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .size(40.dp)
                        .shadow(4.dp, CircleShape, ambientColor = Color(0x261F4E79), spotColor = Color(0x261F4E79))
                        .background(SurfaceWhite.copy(alpha = 0.88f), shape = CircleShape)
                        .border(width = 1.dp, color = SurfaceWhite, shape = CircleShape),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddComment,
                        contentDescription = "New conversation",
                        tint = HelmetBlueDark,
                        modifier = Modifier.size(19.dp),
                    )
                }

                Text(
                    text = stringResource(id = R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center),
                )

                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .size(40.dp)
                        .shadow(4.dp, CircleShape, ambientColor = Color(0x261F4E79), spotColor = Color(0x261F4E79))
                        .background(SurfaceWhite.copy(alpha = 0.88f), shape = CircleShape)
                        .border(width = 1.dp, color = SurfaceWhite, shape = CircleShape),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = stringResource(id = R.string.settings_content_description),
                        tint = HelmetBlueDark,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // "Floating Pipo" ON/OFF switch (synced with Quick Settings tile & PipoOverlayService)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceWhite.copy(alpha = 0.90f),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isFloatingPipoOn) HelmetBlue.copy(alpha = 0.45f) else SoftDivider,
                ),
                shadowElevation = 2.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isFloatingPipoOn) HelmetBlueSoft else Color(0xFFF1F6FA)),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Layers,
                                contentDescription = null,
                                tint = if (isFloatingPipoOn) HelmetBlue else SlateMuted,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Floating Pipo",
                                style = MaterialTheme.typography.titleSmall.copy(
                                    color = InkNavy,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                            Text(
                                text = if (isFloatingPipoOn) "On · Floating over apps" else "Off · Hidden",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = if (isFloatingPipoOn) HelmetBlueDark else SlateMuted,
                                ),
                            )
                        }
                    }

                    Switch(
                        checked = isFloatingPipoOn,
                        onCheckedChange = ::onToggleFloatingPipo,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = SurfaceWhite,
                            checkedTrackColor = HelmetBlue,
                        ),
                    )
                }
            }

            // Entry point for Ask About Screen. The dashboard screen and its route already
            // existed, but nothing in the app ever navigated to it, so the feature could only
            // be reached from the floating Pipo menu.
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceWhite.copy(alpha = 0.9f),
                border = BorderStroke(width = 1.dp, color = SoftDivider),
                shadowElevation = 1.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clickable(onClick = onOpenAskAboutScreen),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFF1F6FA)),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ScreenshotMonitor,
                            contentDescription = null,
                            tint = HelmetBlue,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Ask About Screen",
                            style = MaterialTheme.typography.titleSmall.copy(
                                color = InkNavy,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                        Text(
                            text = "Ask Pipo about what is on your screen",
                            style = MaterialTheme.typography.labelSmall.copy(color = SlateMuted),
                        )
                    }
                }
            }

            if (messages.isEmpty()) {
                Spacer(modifier = Modifier.weight(1f))

                // Enlarged standing animated Pipo mascot (~22% larger than 164dp)
                PipoMascot(
                    size = 200.dp,
                    state = pipoState,
                    idleAnimationEnabled = preferences.pipoIdleAnimationEnabled,
                    wordPulseCounter = wordPulseCounter,
                )

                // Show live status only during active listening / thinking / speaking / error
                if (pipoState != PipoState.IDLE || !statusError.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    AnimatedContent(
                        targetState = Triple(pipoState, liveTranscript, statusError),
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "home_status_transition_empty",
                    ) { (current, transcript, err) ->
                        val (labelText, labelColor) = when {
                            current == PipoState.LISTENING && transcript.isNotBlank() -> transcript to HelmetBlueDark
                            current == PipoState.LISTENING -> stringResource(id = R.string.listening_preview) to HelmetBlue
                            current == PipoState.THINKING -> stringResource(id = R.string.thinking_preview) to HelmetBlue
                            current == PipoState.SPEAKING -> stringResource(id = R.string.speaking_preview) to BeakOrangeDeep
                            else -> err.orEmpty() to Color(0xFFB33822)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(vertical = 2.dp),
                        ) {
                            if (current == PipoState.THINKING) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = HelmetBlue,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(
                                text = labelText,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    color = labelColor,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Large microphone button directly below Pipo
                MicrophoneButton(
                    isActivePreview = isMicListening,
                    onClick = ::onMicClicked,
                )

                Spacer(modifier = Modifier.weight(1f))
            } else {
                Spacer(modifier = Modifier.height(6.dp))

                // Standing animated Pipo mascot (~21% larger than 96dp)
                PipoMascot(
                    size = 116.dp,
                    state = pipoState,
                    idleAnimationEnabled = preferences.pipoIdleAnimationEnabled,
                    wordPulseCounter = wordPulseCounter,
                )

                if (pipoState != PipoState.IDLE || !statusError.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    AnimatedContent(
                        targetState = Triple(pipoState, liveTranscript, statusError),
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "home_status_transition_chat",
                    ) { (current, transcript, err) ->
                        val (labelText, labelColor) = when {
                            current == PipoState.LISTENING && transcript.isNotBlank() -> transcript to HelmetBlueDark
                            current == PipoState.LISTENING -> stringResource(id = R.string.listening_preview) to HelmetBlue
                            current == PipoState.THINKING -> stringResource(id = R.string.thinking_preview) to HelmetBlue
                            current == PipoState.SPEAKING -> stringResource(id = R.string.speaking_preview) to BeakOrangeDeep
                            else -> err.orEmpty() to Color(0xFFB33822)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(vertical = 2.dp),
                        ) {
                            if (current == PipoState.THINKING) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = HelmetBlue,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(
                                text = labelText,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    color = labelColor,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Conversation messages feed (user + AI bubbles)
                LazyColumn(
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    items(items = messages, key = { it.id }) { msg ->
                        val isUser = msg.role.equals("user", ignoreCase = true)
                        Column(
                            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(
                                        topStart = 16.dp,
                                        topEnd = 16.dp,
                                        bottomStart = if (isUser) 16.dp else 4.dp,
                                        bottomEnd = if (isUser) 4.dp else 16.dp,
                                    ),
                                    color = if (isUser) HelmetBlue else SurfaceWhite.copy(alpha = 0.94f),
                                    border = if (isUser) null else BorderStroke(1.dp, SoftDivider),
                                    shadowElevation = 1.dp,
                                    modifier = Modifier.weight(1f, fill = false),
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                        Text(
                                            text = msg.content,
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                color = if (isUser) SurfaceWhite else InkNavy,
                                            ),
                                        )
                                    }
                                }
                                if (!isUser) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    MessageSpeakerButton(
                                        messageId = msg.id,
                                        playbackState = playbackState,
                                        onClick = { voicePlayer.toggleOrPlay(msg.id, msg.content) },
                                    )
                                }
                            }
                            if (!isUser) {
                                MessagePlaybackBar(
                                    messageId = msg.id,
                                    playbackState = playbackState,
                                    onPauseOrResume = {
                                        if (playbackState.status == VoicePlaybackStatus.PLAYING) {
                                            voicePlayer.pause()
                                        } else {
                                            voicePlayer.resume()
                                        }
                                    },
                                    onReplay = { voicePlayer.replay(msg.id, msg.content) },
                                    onStop = { voicePlayer.stop() },
                                )
                            }
                        }
                    }
                }

                MicrophoneButton(
                    isActivePreview = isMicListening,
                    onClick = ::onMicClicked,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }

            // Text input bar below the microphone (speaker + input + send)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
            ) {
                IconButton(
                    onClick = { onSetVoiceMuted(!preferences.voiceMuted) },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(SurfaceWhite.copy(alpha = 0.90f))
                        .border(1.dp, SoftDivider, CircleShape),
                ) {
                    Icon(
                        imageVector = if (preferences.voiceMuted) {
                            Icons.AutoMirrored.Rounded.VolumeOff
                        } else {
                            Icons.AutoMirrored.Rounded.VolumeUp
                        },
                        contentDescription = if (preferences.voiceMuted) "Unmute voice" else "Mute voice",
                        tint = if (preferences.voiceMuted) SlateMuted else HelmetBlueDark,
                        modifier = Modifier.size(20.dp),
                    )
                }

                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = { Text("Ask Pipo…", color = SlateMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(999.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = SurfaceWhite.copy(alpha = 0.96f),
                        unfocusedContainerColor = SurfaceWhite.copy(alpha = 0.90f),
                        focusedBorderColor = HelmetBlue,
                        unfocusedBorderColor = SoftDivider,
                        focusedTextColor = InkNavy,
                        unfocusedTextColor = InkNavy,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = { submitQuery(inputText) },
                    ),
                    modifier = Modifier.weight(1f),
                )

                IconButton(
                    onClick = { submitQuery(inputText) },
                    enabled = inputText.isNotBlank() && pipoState != PipoState.THINKING,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(if (inputText.isNotBlank()) HelmetBlue else HelmetBlueSoft),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Send message",
                        tint = if (inputText.isNotBlank()) SurfaceWhite else SlateMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }

    if (showOverlayPermissionDialog) {
        AlertDialog(
            onDismissRequest = { showOverlayPermissionDialog = false },
            containerColor = SurfaceWhite,
            title = { Text(text = "Allow Floating Pipo", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = "To show Pipo over other apps, allow \"Display over other apps\" in Android Settings. The microphone and AI stay off until you use them.",
                    style = MaterialTheme.typography.bodyMedium.copy(color = InkNavy),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showOverlayPermissionDialog = false
                        pendingEnableAfterSettings = true
                        PermissionStatusHelper.openOverlaySettings(context)
                    },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = HelmetBlue, contentColor = SurfaceWhite),
                ) {
                    Text("Open Settings", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showOverlayPermissionDialog = false }) {
                    Text("Cancel", color = SlateMuted, fontWeight = FontWeight.Medium)
                }
            },
        )
    }
}

@Composable
fun GanaAmbientBackground(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(HelmetBlueSoft.copy(alpha = 0.7f), Color.Transparent),
                center = Offset(size.width * 0.12f, size.height * 0.16f),
                radius = size.width * 0.48f,
            ),
            radius = size.width * 0.48f,
            center = Offset(size.width * 0.12f, size.height * 0.16f),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(CheekBlush.copy(alpha = 0.22f), Color.Transparent),
                center = Offset(size.width * 0.92f, size.height * 0.22f),
                radius = size.width * 0.42f,
            ),
            radius = size.width * 0.42f,
            center = Offset(size.width * 0.92f, size.height * 0.22f),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(DuckYellow.copy(alpha = 0.28f), Color.Transparent),
                center = Offset(size.width * 0.18f, size.height * 0.84f),
                radius = size.width * 0.55f,
            ),
            radius = size.width * 0.55f,
            center = Offset(size.width * 0.18f, size.height * 0.84f),
        )
    }
}
