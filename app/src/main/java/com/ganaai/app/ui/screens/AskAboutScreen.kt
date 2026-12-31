package com.ganaai.app.ui.screens

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.media.projection.MediaProjectionManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ScreenshotMonitor
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ganaai.app.ai.AiConversationTurn
import com.ganaai.app.ai.AiResult
import com.ganaai.app.ai.GeminiClient
import com.ganaai.app.data.prefs.GanaPreferences
import com.ganaai.app.data.repository.ChatRepository
import com.ganaai.app.overlay.ForegroundGameMonitor
import com.ganaai.app.screen.NormalizedRegion
import com.ganaai.app.screen.ScreenCaptureService
import com.ganaai.app.screen.ScreenCaptureState
import com.ganaai.app.screen.ScreenFrameBuffer
import com.ganaai.app.screen.SelectionMode
import com.ganaai.app.screen.SensitiveScreenGuard
import com.ganaai.app.ui.components.MessagePlaybackBar
import com.ganaai.app.ui.components.MessageSpeakerButton
import com.ganaai.app.ui.components.ScreenRegionSelector
import com.ganaai.app.ui.theme.BeakOrangeDeep
import com.ganaai.app.ui.theme.CreamBottom
import com.ganaai.app.ui.theme.DuckYellowSoft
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
import com.ganaai.app.voice.VoicePlaybackStatus
import kotlinx.coroutines.launch

private data class ScreenQaEntry(
    val id: Long,
    val role: String,
    val text: String,
)

/**
 * Complete Ask About Screen experience (Stage 6 + Bug Fix 5):
 * - Pre-consent explanation dialog before official Android MediaProjection prompt.
 * - One-shot capture via [ScreenCaptureService] with obvious Stop & Recapture controls.
 * - Interactive Full / Drag Box / Circle selection with live cropped thumbnail preview.
 * - Privacy controls: Use screenshot context, Use on-screen text focus, Clear context, Stop capture.
 * - Keeps the captured image in memory ONLY for follow-ups in this session; never saves screenshots to disk.
 * - Optionally saves text-only Q&A turns into existing [ChatRepository] (Room + Firestore).
 */
@Composable
fun AskAboutScreen(
    geminiClient: GeminiClient,
    preferences: GanaPreferences,
    chatRepository: ChatRepository? = null,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val captureState by ScreenFrameBuffer.state.collectAsStateWithLifecycle()
    val voicePlayer = remember { GeminiVoicePlayer(context.applicationContext) }
    val playbackState by voicePlayer.state.collectAsStateWithLifecycle()

    var showConsentExplanation by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf(SelectionMode.FULL_SCREEN) }
    var selectedRegion by remember { mutableStateOf<NormalizedRegion?>(null) }
    var thumbnailBitmap by remember { mutableStateOf<Bitmap?>(null) }

    var useScreenshotContext by remember(preferences.screenUseScreenshot) {
        mutableStateOf(preferences.screenUseScreenshot)
    }
    var useOnScreenTextFocus by remember(preferences.screenUseText) {
        mutableStateOf(preferences.screenUseText)
    }

    var initialQuestion by remember { mutableStateOf("What's on my screen? Explain it clearly.") }
    var followUpInput by remember { mutableStateOf("") }
    var isAnalyzing by remember { mutableStateOf(false) }
    var analysisError by remember { mutableStateOf<String?>(null) }
    var screenshotClearedNotice by remember { mutableStateOf(false) }
    var savedConversationId by remember { mutableStateOf<Long?>(null) }
    var nextEntryId by remember { mutableLongStateOf(1L) }
    val qaHistory = remember { mutableStateListOf<ScreenQaEntry>() }

    // Rebuild live cropped thumbnail whenever region or mode changes.
    LaunchedEffect(captureState, selectionMode, selectedRegion) {
        val oldThumb = thumbnailBitmap
        thumbnailBitmap = if (
            captureState is ScreenCaptureState.PreviewReady &&
            selectionMode != SelectionMode.FULL_SCREEN &&
            selectedRegion != null
        ) {
            ScreenFrameBuffer.createSelectionCrop(
                region = selectedRegion!!,
                isCircle = selectionMode == SelectionMode.CIRCLE,
            )
        } else {
            null
        }
        if (oldThumb != null && oldThumb !== thumbnailBitmap && !oldThumb.isRecycled) {
            runCatching { oldThumb.recycle() }
        }
    }

    // Clear retained screenshot bitmaps and stop TTS when leaving this screen.
    DisposableEffect(Unit) {
        onDispose {
            thumbnailBitmap?.takeIf { !it.isRecycled }?.let { runCatching { it.recycle() } }
            thumbnailBitmap = null
            ScreenFrameBuffer.clear()
            voicePlayer.release()
        }
    }

    fun stopCaptureAndRelease() {
        runCatching { context.startService(ScreenCaptureService.stopIntent(context)) }
        thumbnailBitmap?.takeIf { !it.isRecycled }?.let { runCatching { it.recycle() } }
        thumbnailBitmap = null
        selectedRegion = null
        selectionMode = SelectionMode.FULL_SCREEN
        ScreenFrameBuffer.clear()
        screenshotClearedNotice = true
    }

    fun clearScreenContext() {
        stopCaptureAndRelease()
        analysisError = null
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val serviceIntent = ScreenCaptureService.createIntent(
                context = context,
                resultCode = result.resultCode,
                data = result.data!!,
            )
            try {
                ContextCompat.startForegroundService(context, serviceIntent)
            } catch (e: Exception) {
                ScreenFrameBuffer.setError(
                    "Could not start screen capture service: ${e.localizedMessage ?: "unexpected error"}.",
                )
            }
        } else {
            ScreenFrameBuffer.setError("Screen capture permission was canceled. Nothing was captured or uploaded.")
        }
    }

    fun launchConsentDialog() {
        val monitor = ForegroundGameMonitor(context)
        val fgCtx = runCatching { monitor.resolveActiveAppContext() }.getOrNull()
        if (SensitiveScreenGuard.isProtectedPackage(fgCtx?.packageName)) {
            ScreenFrameBuffer.setError(
                "Protected banking, UPI, password, or DRM app detected. Gana AI will not capture or upload this screen.",
            )
            return
        }

        analysisError = null
        screenshotClearedNotice = false
        selectionMode = SelectionMode.FULL_SCREEN
        selectedRegion = null
        mediaProjectionLauncher.launch(ScreenCaptureService.createConsentIntent(context))
    }

    fun saveTextTurnAsync(role: String, text: String, sourceLabel: String?) {
        val repo = chatRepository ?: return
        scope.launch {
            try {
                val convId = savedConversationId ?: repo.createConversation(
                    title = if (!sourceLabel.isNullOrBlank()) "Screen: $sourceLabel" else "Ask About Screen",
                ).also { savedConversationId = it }
                repo.addMessage(conversationId = convId, role = role, content = text)
            } catch (_: Exception) {
                // Keep UI responsive even if local DB write fails.
            }
        }
    }

    fun askAboutCurrentScreen(rawQuestion: String, isFollowUp: Boolean) {
        val cleanQuestion = rawQuestion.trim().ifBlank {
            "What's on my screen? Explain it clearly."
        }
        val preview = captureState as? ScreenCaptureState.PreviewReady
        val shouldSendImage = useScreenshotContext && ScreenFrameBuffer.hasActiveBitmap()
        val encodedImage = if (shouldSendImage) {
            val cropRegion = if (selectionMode != SelectionMode.FULL_SCREEN) selectedRegion else null
            ScreenFrameBuffer.encodeCurrentAsBase64Jpeg(
                region = cropRegion,
                isCircle = selectionMode == SelectionMode.CIRCLE,
                quality = 82,
            )
        } else {
            null
        }

        if (shouldSendImage && encodedImage.isNullOrBlank()) {
            analysisError = "Could not prepare the screenshot for analysis. Please capture again."
            return
        }

        val promptQuestion = buildString {
            if (!preview?.sourceAppLabel.isNullOrBlank()) {
                append("[Active app context: ${preview?.sourceAppLabel}] ")
            }
            if (selectionMode != SelectionMode.FULL_SCREEN && selectedRegion != null) {
                val shape = if (selectionMode == SelectionMode.CIRCLE) "circled" else "selected"
                append("[Focus strictly on the $shape region cropped in this image.] ")
            }
            // Only meaningful when a screenshot is actually being sent.
            if (useOnScreenTextFocus && shouldSendImage) {
                append("[Read and explain any relevant visible text accurately.] ")
            }
            append(cleanQuestion)
        }

        val historyTurns = if (isFollowUp) {
            qaHistory.map { AiConversationTurn(role = it.role, content = it.text) }
        } else {
            emptyList()
        }

        qaHistory.add(ScreenQaEntry(id = nextEntryId++, role = "user", text = cleanQuestion))
        saveTextTurnAsync("user", cleanQuestion, preview?.sourceAppLabel)
        analysisError = null
        isAnalyzing = true

        scope.launch {
            val result = geminiClient.analyzeScreen(
                imageBase64Jpeg = encodedImage,
                userQuestion = promptQuestion,
                history = historyTurns,
            )
            isAnalyzing = false
            handleGeminiScreenResult(
                result = result,
                onSuccess = { reply ->
                    val entryId = nextEntryId++
                    qaHistory.add(ScreenQaEntry(id = entryId, role = "assistant", text = reply))
                    saveTextTurnAsync("assistant", reply, preview?.sourceAppLabel)
                    if (!preferences.voiceMuted && preferences.autoPlayVoice) {
                        voicePlayer.play(messageId = entryId, text = reply)
                    }
                },
                onError = { msg -> analysisError = msg },
            )
        }
    }

    val quickPrompts = listOf(
        "What is this video about?",
        "Explain this error",
        "What does this button do?",
        "Read visible text",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(SkyTop, SkyMid, CreamBottom))),
    ) {
        GanaAmbientBackground()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
        ) {
            // Top bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                IconButton(
                    onClick = {
                        stopCaptureAndRelease()
                        voicePlayer.stop()
                        onBack()
                    },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(SurfaceWhite.copy(alpha = 0.88f)),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = HelmetBlueDark,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Ask About Screen", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "One-shot capture · select or circle · never saved to disk",
                        style = MaterialTheme.typography.bodySmall.copy(color = SlateMuted),
                    )
                }
                if (captureState is ScreenCaptureState.Capturing || captureState is ScreenCaptureState.PreviewReady) {
                    IconButton(onClick = ::stopCaptureAndRelease) {
                        Icon(
                            imageVector = Icons.Rounded.StopCircle,
                            contentDescription = "Stop capture",
                            tint = BeakOrangeDeep,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Primary capture action card
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = SurfaceWhite.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, SoftDivider),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(DuckYellowSoft),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ScreenshotMonitor,
                                contentDescription = null,
                                tint = InkNavy,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Capture & Ask Pipo", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Explicit consent each time. Drag a box or circle any area.",
                                style = MaterialTheme.typography.bodySmall.copy(color = SlateMuted),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = { showConsentExplanation = true },
                        enabled = captureState !is ScreenCaptureState.Capturing && !isAnalyzing,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = HelmetBlue,
                            contentColor = SurfaceWhite,
                        ),
                        contentPadding = PaddingValues(vertical = 12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.ScreenshotMonitor, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Ask Pipo About My Screen", fontWeight = FontWeight.SemiBold)
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Shield, contentDescription = null, tint = Color(0xFF1D6F42), modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Respects FLAG_SECURE. Banking, UPI & DRM screens stay private.",
                            style = MaterialTheme.typography.labelSmall.copy(color = SlateMuted),
                        )
                    }
                }
            }

            // Capturing state with Stop button
            if (captureState is ScreenCaptureState.Capturing) {
                Spacer(modifier = Modifier.height(12.dp))
                StatusInfoCard(
                    loading = true,
                    text = "Capturing one frame and stopping immediately…",
                    isError = false,
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = ::stopCaptureAndRelease,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.StopCircle, contentDescription = null, tint = BeakOrangeDeep, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Stop Capture", color = BeakOrangeDeep)
                }
            }

            // Capture or analysis errors
            if (captureState is ScreenCaptureState.Error) {
                Spacer(modifier = Modifier.height(12.dp))
                StatusInfoCard(
                    loading = false,
                    text = (captureState as ScreenCaptureState.Error).message,
                    isError = true,
                )
            }
            if (!analysisError.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                StatusInfoCard(loading = false, text = analysisError.orEmpty(), isError = true)
            }

            // Preview + Interactive Drag/Circle Selection + Confirm/Cancel/Recapture
            if (captureState is ScreenCaptureState.PreviewReady) {
                val preview = captureState as ScreenCaptureState.PreviewReady
                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = SurfaceWhite.copy(alpha = 0.96f),
                    border = BorderStroke(1.dp, HelmetBlue.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Preview & Select Region", style = MaterialTheme.typography.titleMedium)
                            if (!preview.sourceAppLabel.isNullOrBlank()) {
                                Text(
                                    text = preview.sourceAppLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = HelmetBlueDark,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(HelmetBlueSoft)
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        ScreenRegionSelector(
                            bitmap = preview.bitmap,
                            mode = selectionMode,
                            selectedRegion = selectedRegion,
                            onModeChange = { selectionMode = it },
                            onRegionChanged = { selectedRegion = it },
                        )

                        // Selected region thumbnail preview
                        val thumb = thumbnailBitmap
                        if (thumb != null && !thumb.isRecycled) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFFF3F6FA))
                                    .padding(8.dp),
                            ) {
                                Image(
                                    bitmap = thumb.asImageBitmap(),
                                    contentDescription = "Selected region thumbnail",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.White),
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = if (selectionMode == SelectionMode.CIRCLE) {
                                            "Circled region selected"
                                        } else {
                                            "Region selected"
                                        },
                                        style = MaterialTheme.typography.labelLarge.copy(color = InkNavy),
                                    )
                                    Text(
                                        text = "Only this cropped area will be sent to Gemini.",
                                        style = MaterialTheme.typography.labelSmall.copy(color = SlateMuted),
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        // Quick prompt suggestions
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                        ) {
                            quickPrompts.forEach { prompt ->
                                AssistChip(
                                    onClick = { initialQuestion = prompt },
                                    label = { Text(prompt, style = MaterialTheme.typography.labelSmall) },
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = initialQuestion,
                            onValueChange = { initialQuestion = it },
                            label = { Text("Ask Pipo about this screen") },
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = HelmetBlue,
                                unfocusedBorderColor = SoftDivider,
                                focusedTextColor = InkNavy,
                                unfocusedTextColor = InkNavy,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            OutlinedButton(
                                onClick = ::clearScreenContext,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, SoftDivider),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = BeakOrangeDeep, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Cancel", color = BeakOrangeDeep)
                            }
                            OutlinedButton(
                                onClick = { showConsentExplanation = true },
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, SoftDivider),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = HelmetBlueDark, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Recapture", color = HelmetBlueDark)
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = { askAboutCurrentScreen(initialQuestion, isFollowUp = false) },
                            enabled = !isAnalyzing,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = HelmetBlue, contentColor = SurfaceWhite),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Confirm & Send to Pipo", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // Privacy Controls card
            Spacer(modifier = Modifier.height(12.dp))
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = SurfaceWhite.copy(alpha = 0.90f),
                border = BorderStroke(1.dp, SoftDivider),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Privacy Controls", style = MaterialTheme.typography.titleSmall.copy(color = InkNavy))
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Use screenshot context", style = MaterialTheme.typography.bodySmall.copy(color = InkNavy))
                            Text("Include captured image on questions & follow-ups", style = MaterialTheme.typography.labelSmall.copy(color = SlateMuted))
                        }
                        Switch(
                            checked = useScreenshotContext,
                            onCheckedChange = { useScreenshotContext = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = SurfaceWhite, checkedTrackColor = HelmetBlue),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Use on-screen text focus", style = MaterialTheme.typography.bodySmall.copy(color = InkNavy))
                            Text("Ask Gemini to carefully read visible text & errors", style = MaterialTheme.typography.labelSmall.copy(color = SlateMuted))
                        }
                        Switch(
                            checked = useOnScreenTextFocus,
                            onCheckedChange = { useOnScreenTextFocus = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = SurfaceWhite, checkedTrackColor = HelmetBlue),
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = ::clearScreenContext) {
                            Text("Clear screen context", color = BeakOrangeDeep)
                        }
                        TextButton(onClick = ::stopCaptureAndRelease) {
                            Text("Stop screen capture", color = SlateMuted)
                        }
                    }
                }
            }

            if (screenshotClearedNotice) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(shape = RoundedCornerShape(999.dp), color = Color(0xFFDDF5E6)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Color(0xFF1D6F42), modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Screen context cleared from memory",
                            style = MaterialTheme.typography.labelMedium.copy(color = Color(0xFF1D6F42)),
                        )
                    }
                }
            }

            if (isAnalyzing) {
                Spacer(modifier = Modifier.height(12.dp))
                StatusInfoCard(loading = true, text = "Pipo is analysing your screen…", isError = false)
            }

            // Conversational Q&A list + Follow-up input
            if (qaHistory.isNotEmpty()) {
                Spacer(modifier = Modifier.height(14.dp))
                qaHistory.forEach { entry ->
                    val isUser = entry.role == "user"
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = if (isUser) HelmetBlueSoft else SurfaceWhite.copy(alpha = 0.96f),
                        border = BorderStroke(1.dp, SoftDivider),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = if (isUser) "You" else "Pipo",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        color = if (isUser) HelmetBlueDark else InkNavy,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                )
                                if (!isUser) {
                                    MessageSpeakerButton(
                                        messageId = entry.id,
                                        playbackState = playbackState,
                                        onClick = { voicePlayer.toggleOrPlay(entry.id, entry.text) },
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = entry.text,
                                style = MaterialTheme.typography.bodyMedium.copy(color = InkNavy),
                            )
                            if (!isUser) {
                                MessagePlaybackBar(
                                    messageId = entry.id,
                                    playbackState = playbackState,
                                    onPauseOrResume = {
                                        if (playbackState.status == VoicePlaybackStatus.PLAYING) {
                                            voicePlayer.pause()
                                        } else {
                                            voicePlayer.resume()
                                        }
                                    },
                                    onReplay = { voicePlayer.replay(entry.id, entry.text) },
                                    onStop = { voicePlayer.stop() },
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinedTextField(
                        value = followUpInput,
                        onValueChange = { followUpInput = it },
                        placeholder = { Text("Ask a follow-up about this screen…") },
                        singleLine = true,
                        shape = RoundedCornerShape(999.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = SurfaceWhite,
                            unfocusedContainerColor = SurfaceWhite.copy(alpha = 0.92f),
                            focusedBorderColor = HelmetBlue,
                            unfocusedBorderColor = SoftDivider,
                            focusedTextColor = InkNavy,
                            unfocusedTextColor = InkNavy,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = {
                            val q = followUpInput
                            followUpInput = ""
                            askAboutCurrentScreen(q, isFollowUp = true)
                        },
                        enabled = followUpInput.isNotBlank() && !isAnalyzing,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(if (followUpInput.isNotBlank() && !isAnalyzing) HelmetBlue else SoftDivider),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send follow-up", tint = SurfaceWhite)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                TextButton(
                    onClick = {
                        clearScreenContext()
                        voicePlayer.stop()
                        qaHistory.clear()
                        savedConversationId = null
                    },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text("Clear conversation & start over", color = SlateMuted)
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (showConsentExplanation) {
        AlertDialog(
            onDismissRequest = { showConsentExplanation = false },
            containerColor = SurfaceWhite,
            icon = { Icon(Icons.Rounded.Shield, contentDescription = null, tint = HelmetBlueDark) },
            title = { Text("Before Capturing Your Screen", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("• Android will ask your permission to capture one single frame.", style = MaterialTheme.typography.bodyMedium)
                    Text("• Capture stops immediately after taking 1 snapshot — no background recording.", style = MaterialTheme.typography.bodyMedium)
                    Text("• You can drag a box or circle a specific region before confirming upload.", style = MaterialTheme.typography.bodyMedium)
                    Text("• Banking, UPI, password, and DRM apps protected by FLAG_SECURE are blocked.", style = MaterialTheme.typography.bodyMedium)
                    Text("• Screenshots stay in memory only for your follow-up questions and are cleared when you stop or leave.", style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConsentExplanation = false
                        launchConsentDialog()
                    },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = HelmetBlue, contentColor = SurfaceWhite),
                ) {
                    Text("Continue")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConsentExplanation = false }) {
                    Text("Cancel", color = SlateMuted)
                }
            },
        )
    }
}

@Composable
private fun StatusInfoCard(
    loading: Boolean,
    text: String,
    isError: Boolean,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (isError) Color(0xFFFFEAE6) else SurfaceWhite.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, if (isError) Color(0xFFF3B5AA) else SoftDivider),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(14.dp),
        ) {
            if (loading) {
                CircularProgressIndicator(strokeWidth = 2.dp, color = HelmetBlue, modifier = Modifier.size(18.dp))
            } else {
                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = BeakOrangeDeep, modifier = Modifier.size(20.dp))
            }
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall.copy(color = if (isError) BeakOrangeDeep else InkNavy),
                textAlign = TextAlign.Start,
            )
        }
    }
}

private fun handleGeminiScreenResult(
    result: AiResult,
    onSuccess: (String) -> Unit,
    onError: (String) -> Unit,
) {
    when (result) {
        is AiResult.Success -> onSuccess(result.response.displayText)
        is AiResult.MissingApiKey -> onError(result.message)
        is AiResult.Offline -> onError(result.message)
        is AiResult.Timeout -> onError(result.message)
        is AiResult.RateLimited -> onError(result.message)
        is AiResult.ApiError -> onError(result.message)
    }
}
