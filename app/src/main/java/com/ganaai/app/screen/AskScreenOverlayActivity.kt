package com.ganaai.app.screen

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ganaai.app.GanaApplication
import com.ganaai.app.ai.AiConversationTurn
import com.ganaai.app.ai.AiResult
import com.ganaai.app.ai.GeminiClient
import com.ganaai.app.data.prefs.GanaPreferences
import com.ganaai.app.overlay.ForegroundGameMonitor
import com.ganaai.app.ui.theme.BeakOrange
import com.ganaai.app.ui.theme.BeakOrangeDeep
import com.ganaai.app.ui.theme.DuckYellow
import com.ganaai.app.ui.theme.GanaAITheme
import com.ganaai.app.ui.theme.HelmetBlue
import com.ganaai.app.ui.theme.HelmetBlueDark
import com.ganaai.app.ui.theme.InkNavy
import com.ganaai.app.ui.theme.SlateMuted
import com.ganaai.app.ui.theme.SurfaceWhite
import com.ganaai.app.voice.SpeechInputManager
import kotlinx.coroutines.launch

/**
 * Transparent Ask Pipo screen-selection overlay:
 * - Preserves the real Android status bar and underlying screen completely unchanged.
 * - Floating light blue-grey glass toolbar with exactly 4 controls: Circle, Box, Undo, Close.
 * - Floating bottom pill input bar with orange mic button, "Ask something..." field, and blue send button.
 */
class AskScreenOverlayActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
        )
        val app = application as GanaApplication
        setContent {
            GanaAITheme {
                AskScreenOverlayContent(
                    app = app,
                    onClose = { finishOverlay() },
                )
            }
        }
    }

    private fun finishOverlay() {
        runCatching { startService(ScreenCaptureService.stopIntent(this)) }
        ScreenFrameBuffer.clear()
        finish()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    override fun onDestroy() {
        runCatching { startService(ScreenCaptureService.stopIntent(this)) }
        ScreenFrameBuffer.clear()
        super.onDestroy()
    }

    companion object {
        fun createIntent(context: Context): Intent =
            Intent(context, AskScreenOverlayActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION,
                )
            }
    }
}

@Composable
private fun AskScreenOverlayContent(
    app: GanaApplication,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val geminiClient = remember { GeminiClient() }
    val captureState by ScreenFrameBuffer.state.collectAsStateWithLifecycle()
    val preferences by app.preferencesRepository.preferences.collectAsStateWithLifecycle(
        initialValue = GanaPreferences(),
    )

    val handoff = remember { ScreenSelectionHandoff() }
    var overlayStage by remember { mutableStateOf(AskOverlayStage.SELECTING) }

    var selectionMode by remember { mutableStateOf(SelectionMode.CIRCLE) }
    var selectedRegion by remember { mutableStateOf<NormalizedRegion?>(null) }
    var attachedIsCircle by remember { mutableStateOf(true) }
    var thumbnailAttached by remember { mutableStateOf(false) }
    var thumbnailBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    val freehandPoints = remember { mutableStateListOf<Offset>() }

    var promptText by remember { mutableStateOf("") }
    var isAnalyzing by remember { mutableStateOf(false) }
    var isMicListening by remember { mutableStateOf(false) }
    var assistantReply by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var savedConversationId by remember { mutableStateOf<Long?>(null) }
    val sessionHistory = remember { mutableStateListOf<AiConversationTurn>() }
    val promptFocusRequester = remember { FocusRequester() }
    val speechInput = remember { SpeechInputManager(context.applicationContext) }

    fun recycleThumbnail() {
        val old = thumbnailBitmap
        thumbnailBitmap = null
        thumbnailAttached = false
        if (old != null && !old.isRecycled) {
            runCatching { old.recycle() }
        }
    }

    fun undoSelection() {
        freehandPoints.clear()
        selectedRegion = null
        recycleThumbnail()
        if (overlayStage == AskOverlayStage.PROMPT_BAR) {
            handoff.returnToSelection()
            overlayStage = AskOverlayStage.SELECTING
        }
        errorMessage = null
    }

    fun startMicInput() {
        if (isMicListening || speechInput.isListening) {
            speechInput.stop()
            isMicListening = false
            return
        }
        errorMessage = null
        isMicListening = true
        speechInput.startOneShot(
            onReady = { },
            onRmsChanged = { },
            onPartialResult = { partial -> promptText = partial },
            onResult = { spoken ->
                isMicListening = false
                if (spoken.isNotBlank()) promptText = spoken
            },
            onError = { err ->
                isMicListening = false
                errorMessage = err
            },
        )
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            startMicInput()
        } else {
            errorMessage = "Allow Microphone permission to use voice input."
        }
    }

    fun onMicClicked() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.RECORD_AUDIO,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (granted) {
            startMicInput()
        } else {
            micPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
        }
    }

    fun buildThumbnailForRegion(region: NormalizedRegion, isCircle: Boolean) {
        val old = thumbnailBitmap
        val cropped = ScreenFrameBuffer.createSelectionCrop(region = region, isCircle = isCircle)
        thumbnailBitmap = cropped
        thumbnailAttached = cropped != null
        attachedIsCircle = isCircle
        if (old != null && old !== cropped && !old.isRecycled) {
            runCatching { old.recycle() }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            speechInput.destroy()
            recycleThumbnail()
        }
    }

    // Automatically focus the prompt field when transitioning to Pipo's prompt bar.
    LaunchedEffect(overlayStage) {
        if (overlayStage == AskOverlayStage.PROMPT_BAR) {
            runCatching { promptFocusRequester.requestFocus() }
        }
    }

    // Immediately transition SELECTING -> PROMPT_BAR once the single frame is captured.
    LaunchedEffect(captureState) {
        when (val state = captureState) {
            is ScreenCaptureState.PreviewReady -> {
                val pending = handoff.onSingleFrameCaptured()
                overlayStage = handoff.stage
                val targetRegion = pending?.region ?: selectedRegion
                val targetCircle = pending?.isCircle ?: (selectionMode == SelectionMode.CIRCLE)
                if (targetRegion != null) {
                    selectedRegion = targetRegion
                    buildThumbnailForRegion(region = targetRegion, isCircle = targetCircle)
                    overlayStage = AskOverlayStage.PROMPT_BAR
                }
                freehandPoints.clear()
                errorMessage = null
            }

            is ScreenCaptureState.Error -> {
                handoff.onCaptureFailed()
                overlayStage = AskOverlayStage.SELECTING
                errorMessage = state.message
            }

            ScreenCaptureState.Capturing -> {
                overlayStage = AskOverlayStage.CAPTURING
                errorMessage = null
            }

            ScreenCaptureState.Idle -> Unit
        }
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            if (!handoff.onConsentApproved()) return@rememberLauncherForActivityResult
            // Hide the selection overlay immediately so the captured frame shows the clean app.
            overlayStage = AskOverlayStage.CAPTURING
            val serviceIntent = ScreenCaptureService.createIntent(
                context = context,
                resultCode = result.resultCode,
                data = result.data!!,
            )
            try {
                ContextCompat.startForegroundService(context, serviceIntent)
            } catch (e: Exception) {
                handoff.onCaptureFailed()
                overlayStage = AskOverlayStage.SELECTING
                errorMessage = "Could not start screen capture: ${e.localizedMessage ?: "unexpected error"}."
            }
        } else {
            handoff.onConsentCanceled()
            overlayStage = AskOverlayStage.SELECTING
            errorMessage = "Screen capture permission was canceled. Nothing was captured or sent."
        }
    }

    fun requestSingleFrameCapture(regionAfterCapture: NormalizedRegion?) {
        val monitor = ForegroundGameMonitor(context)
        val fgCtx = runCatching { monitor.resolveActiveAppContext() }.getOrNull()
        if (SensitiveScreenGuard.isProtectedPackage(fgCtx?.packageName)) {
            errorMessage =
                "Protected banking, UPI, password, or DRM app detected. Gana AI will not capture this screen."
            return
        }
        val isCircle = selectionMode == SelectionMode.CIRCLE
        if (!handoff.beginConsentRequest(region = regionAfterCapture, isCircle = isCircle)) {
            // Prevent duplicate MediaProjection requests while consent or capture is active.
            return
        }
        errorMessage = null
        mediaProjectionLauncher.launch(ScreenCaptureService.createConsentIntent(context))
    }

    fun sendQuestion() {
        val cleanQuestion = promptText.trim().ifBlank {
            "What is this? Explain it clearly."
        }
        val canAttachScreenshot = preferences.screenUseScreenshot &&
            thumbnailAttached &&
            ScreenFrameBuffer.hasActiveBitmap()
        val encodedImage = if (canAttachScreenshot) {
            ScreenFrameBuffer.encodeCurrentAsBase64Jpeg(
                region = selectedRegion,
                isCircle = attachedIsCircle,
                quality = 82,
            )
        } else {
            null
        }

        if (canAttachScreenshot && encodedImage.isNullOrBlank()) {
            errorMessage = "Could not crop the selected region. Please select again."
            return
        }

        if (!canAttachScreenshot && !preferences.screenUseText) {
            errorMessage = "Both screenshot and screen text are turned OFF in Settings → Screen Context."
            return
        }

        val preview = captureState as? ScreenCaptureState.PreviewReady
        val fullPrompt = buildString {
            if (!preview?.sourceAppLabel.isNullOrBlank()) {
                append("[Active app: ${preview?.sourceAppLabel}] ")
            }
            if (canAttachScreenshot && selectedRegion != null) {
                val shape = if (attachedIsCircle) "circled" else "boxed"
                append("[Focus strictly on the $shape cropped region.] ")
            }
            if (preferences.screenUseText) {
                append("[Read and explain any visible text accurately.] ")
            }
            append(cleanQuestion)
        }

        isAnalyzing = true
        errorMessage = null
        val userTurn = AiConversationTurn(role = "user", content = cleanQuestion)
        val historySnapshot = sessionHistory.toList()
        sessionHistory.add(userTurn)
        promptText = ""

        scope.launch {
            val result = geminiClient.analyzeScreen(
                imageBase64Jpeg = encodedImage,
                userQuestion = fullPrompt,
                history = historySnapshot,
            )
            isAnalyzing = false
            when (result) {
                is AiResult.Success -> {
                    val reply = result.response.displayText
                    assistantReply = reply
                    sessionHistory.add(AiConversationTurn(role = "assistant", content = reply))
                    try {
                        val convId = savedConversationId ?: app.chatRepository.createConversation(
                            title = if (!preview?.sourceAppLabel.isNullOrBlank()) {
                                "Screen: ${preview?.sourceAppLabel}"
                            } else {
                                "Ask About Screen"
                            },
                        ).also { savedConversationId = it }
                        app.chatRepository.addMessage(convId, "user", cleanQuestion)
                        app.chatRepository.addMessage(convId, "assistant", reply)
                    } catch (_: Exception) {
                    }
                }

                is AiResult.MissingApiKey -> errorMessage = result.message
                is AiResult.Offline -> errorMessage = result.message
                is AiResult.Timeout -> errorMessage = result.message
                is AiResult.RateLimited -> errorMessage = result.message
                is AiResult.ApiError -> errorMessage = result.message
            }
        }
    }

    val isCapturing = overlayStage == AskOverlayStage.CAPTURING
    val isSelecting = overlayStage == AskOverlayStage.SELECTING

    // Light blue-grey translucent glass colors matched to the reference screenshot
    val glassBg = Color(0xC2BDD2E4)
    val glassBorder = Color(0x99E4F1FF)
    val selectedPillBg = Color(0x886FB4EC)
    val toolbarDarkNavy = Color(0xFF162436)
    val selectedBlue = Color(0xFF1967D2)

    // Background screen stays COMPLETELY unchanged: zero dim, zero tint, zero border.
    Box(modifier = Modifier.fillMaxSize()) {
        // Selection canvas is active ONLY during SELECTING stage (no background dim).
        if (isSelecting) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(selectionMode, captureState, isCapturing) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                val sx = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                val sy = (offset.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                dragStart = Offset(sx, sy)
                                freehandPoints.clear()
                                if (selectionMode == SelectionMode.CIRCLE) {
                                    freehandPoints.add(Offset(sx, sy))
                                }
                                selectedRegion = ScreenRegionMath.fromDragPoints(sx, sy, sx, sy, selectionMode)
                                errorMessage = null
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val start = dragStart ?: return@detectDragGestures
                                val ex = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                val ey = (change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                if (selectionMode == SelectionMode.CIRCLE) {
                                    freehandPoints.add(Offset(ex, ey))
                                    selectedRegion = ScreenRegionMath.fromStrokePoints(
                                        xs = freehandPoints.map { it.x },
                                        ys = freehandPoints.map { it.y },
                                    )
                                } else {
                                    selectedRegion = ScreenRegionMath.fromDragPoints(
                                        start.x,
                                        start.y,
                                        ex,
                                        ey,
                                        SelectionMode.RECTANGLE,
                                    )
                                }
                            },
                            onDragEnd = {
                                val region = selectedRegion
                                dragStart = null
                                if (region != null) {
                                    if (ScreenFrameBuffer.hasActiveBitmap()) {
                                        buildThumbnailForRegion(
                                            region = region,
                                            isCircle = selectionMode == SelectionMode.CIRCLE,
                                        )
                                        freehandPoints.clear()
                                        overlayStage = AskOverlayStage.PROMPT_BAR
                                    } else {
                                        requestSingleFrameCapture(regionAfterCapture = region)
                                    }
                                }
                            },
                            onDragCancel = { dragStart = null },
                        )
                    },
            ) {
                val activeRegion = selectedRegion
                if (selectionMode == SelectionMode.CIRCLE && freehandPoints.size > 1) {
                    val path = Path().apply {
                        moveTo(freehandPoints.first().x * size.width, freehandPoints.first().y * size.height)
                        for (i in 1 until freehandPoints.size) {
                            lineTo(freehandPoints[i].x * size.width, freehandPoints[i].y * size.height)
                        }
                    }
                    drawPath(
                        path = path,
                        color = HelmetBlue,
                        style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                } else if (activeRegion != null) {
                    val leftPx = activeRegion.left * size.width
                    val topPx = activeRegion.top * size.height
                    val wPx = activeRegion.width * size.width
                    val hPx = activeRegion.height * size.height
                    if (selectionMode == SelectionMode.CIRCLE) {
                        drawOval(
                            color = HelmetBlue,
                            topLeft = Offset(leftPx, topPx),
                            size = Size(wPx, hPx),
                            style = Stroke(width = 3.dp.toPx()),
                        )
                    } else {
                        drawRoundRect(
                            color = HelmetBlue,
                            topLeft = Offset(leftPx, topPx),
                            size = Size(wPx, hPx),
                            cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                            style = Stroke(width = 3.dp.toPx()),
                        )
                    }
                }
            }
        }

        // Top floating full-width horizontal glass toolbar (hidden ONLY during CAPTURING so frame is clean).
        // Contains EXACTLY these 4 controls separated by thin vertical dividers: Circle | Box | Undo | Close (X).
        if (!isCapturing) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 8.dp, start = 12.dp, end = 12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = glassBg,
                    border = BorderStroke(1.dp, glassBorder),
                    shadowElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                    ) {
                        OverlayDashedModePill(
                            selected = selectionMode == SelectionMode.CIRCLE,
                            selectedBg = selectedPillBg,
                            contentColor = if (selectionMode == SelectionMode.CIRCLE) selectedBlue else toolbarDarkNavy,
                            labelColor = if (selectionMode == SelectionMode.CIRCLE) Color(0xFF163D66) else toolbarDarkNavy,
                            label = "Circle",
                            isCircleIcon = true,
                            onClick = {
                                selectionMode = SelectionMode.CIRCLE
                                if (overlayStage == AskOverlayStage.PROMPT_BAR) {
                                    handoff.returnToSelection()
                                    overlayStage = AskOverlayStage.SELECTING
                                }
                            },
                            modifier = Modifier.weight(1.3f),
                        )

                        ToolbarVerticalDivider(color = toolbarDarkNavy.copy(alpha = 0.25f))

                        OverlayDashedModePill(
                            selected = selectionMode == SelectionMode.RECTANGLE,
                            selectedBg = selectedPillBg,
                            contentColor = if (selectionMode == SelectionMode.RECTANGLE) selectedBlue else toolbarDarkNavy,
                            labelColor = if (selectionMode == SelectionMode.RECTANGLE) Color(0xFF163D66) else toolbarDarkNavy,
                            label = "Box",
                            isCircleIcon = false,
                            onClick = {
                                selectionMode = SelectionMode.RECTANGLE
                                if (overlayStage == AskOverlayStage.PROMPT_BAR) {
                                    handoff.returnToSelection()
                                    overlayStage = AskOverlayStage.SELECTING
                                }
                            },
                            modifier = Modifier.weight(1.1f),
                        )

                        ToolbarVerticalDivider(color = toolbarDarkNavy.copy(alpha = 0.25f))

                        OverlayIconAction(
                            icon = Icons.AutoMirrored.Rounded.Undo,
                            tint = toolbarDarkNavy,
                            contentDescription = "Undo",
                            onClick = { undoSelection() },
                            modifier = Modifier.weight(0.75f),
                        )

                        ToolbarVerticalDivider(color = toolbarDarkNavy.copy(alpha = 0.25f))

                        OverlayIconAction(
                            icon = Icons.Rounded.Close,
                            tint = toolbarDarkNavy,
                            contentDescription = "Close",
                            onClick = { onClose() },
                            modifier = Modifier.weight(0.75f),
                        )
                    }
                }
            }
        }

        // Bottom Ask Pipo input bar (hidden ONLY during CAPTURING so frame is clean).
        if (!isCapturing) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 14.dp, vertical = 14.dp),
            ) {
                // Reply card shown ONLY while analyzing or after Pipo answers
                if (assistantReply != null || isAnalyzing) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = glassBg.copy(alpha = 0.94f),
                        shadowElevation = 6.dp,
                        border = BorderStroke(1.dp, glassBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .padding(14.dp)
                                .heightIn(max = 220.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = HelmetBlueDark,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Pipo",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            color = InkNavy,
                                            fontWeight = FontWeight.Bold,
                                        ),
                                    )
                                }
                                if (!isAnalyzing) {
                                    IconButton(
                                        onClick = { assistantReply = null },
                                        modifier = Modifier.size(24.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Dismiss reply",
                                            tint = InkNavy,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            if (isAnalyzing) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        color = HelmetBlue,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Thinking…",
                                        style = MaterialTheme.typography.bodyMedium.copy(color = InkNavy),
                                    )
                                }
                            } else {
                                Text(
                                    text = assistantReply.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium.copy(color = InkNavy),
                                )
                            }
                        }
                    }
                }

                // Error toast strip ONLY when an actual error occurs
                if (errorMessage != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xE83A1C12),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = errorMessage.orEmpty(),
                            style = MaterialTheme.typography.labelSmall.copy(color = Color(0xFFFFD9C9)),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }

                // Wide horizontal pill-shaped glass input bar matched to reference screenshot:
                // Orange circular mic (left) | optional cropped thumbnail | "Ask something..." | Bright blue send (right)
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = glassBg,
                    shadowElevation = 6.dp,
                    border = BorderStroke(1.dp, glassBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 58.dp)
                            .padding(horizontal = 9.dp, vertical = 6.dp),
                    ) {
                        // Orange circular microphone button on the left
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(44.dp)
                                .shadow(3.dp, CircleShape)
                                .clip(CircleShape)
                                .background(if (isMicListening) BeakOrangeDeep else Color(0xFFFF7A1A))
                                .clickable { onMicClicked() },
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = if (isMicListening) "Stop listening" else "Voice input",
                                tint = SurfaceWhite,
                                modifier = Modifier.size(22.dp),
                            )
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        if (thumbnailAttached && thumbnailBitmap != null && !thumbnailBitmap!!.isRecycled && preferences.screenUseScreenshot) {
                            Box(modifier = Modifier.padding(end = 6.dp)) {
                                Image(
                                    bitmap = thumbnailBitmap!!.asImageBitmap(),
                                    contentDescription = "Selected screen region thumbnail",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .border(1.dp, HelmetBlue, RoundedCornerShape(10.dp)),
                                )
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .align(Alignment.TopEnd)
                                        .offset(x = 4.dp, y = (-4).dp)
                                        .clip(CircleShape)
                                        .background(InkNavy)
                                        .clickable {
                                            recycleThumbnail()
                                            selectedRegion = null
                                            freehandPoints.clear()
                                        },
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Remove thumbnail",
                                        tint = SurfaceWhite,
                                        modifier = Modifier.size(10.dp),
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = promptText,
                            onValueChange = { promptText = it },
                            placeholder = {
                                Text(
                                    text = "Ask something...",
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        color = Color(0xFF3E4E60),
                                    ),
                                )
                            },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent,
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedTextColor = toolbarDarkNavy,
                                unfocusedTextColor = toolbarDarkNavy,
                                cursorColor = selectedBlue,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(promptFocusRequester),
                        )

                        Spacer(modifier = Modifier.width(6.dp))

                        // Bright blue circular send button on the right
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(44.dp)
                                .shadow(3.dp, CircleShape)
                                .clip(CircleShape)
                                .background(if (isAnalyzing) Color(0x991E88E5) else Color(0xFF1E88E5))
                                .clickable(enabled = !isAnalyzing) { sendQuestion() },
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                contentDescription = "Send to Pipo",
                                tint = SurfaceWhite,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolbarVerticalDivider(color: Color) {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(22.dp)
            .background(color),
    )
}

@Composable
private fun OverlayDashedModePill(
    selected: Boolean,
    selectedBg: Color,
    contentColor: Color,
    labelColor: Color,
    label: String,
    isCircleIcon: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) selectedBg else Color.Transparent,
        modifier = modifier
            .height(40.dp)
            .clickable { onClick() },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
        ) {
            Canvas(modifier = Modifier.size(18.dp)) {
                val stroke = Stroke(
                    width = 1.8.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(
                        floatArrayOf(3.5.dp.toPx(), 2.8.dp.toPx()),
                        0f,
                    ),
                )
                if (isCircleIcon) {
                    drawCircle(
                        color = contentColor,
                        radius = size.minDimension / 2f - 1.dp.toPx(),
                        style = stroke,
                    )
                } else {
                    drawRoundRect(
                        color = contentColor,
                        topLeft = Offset(1.dp.toPx(), 1.dp.toPx()),
                        size = Size(size.width - 2.dp.toPx(), size.height - 2.dp.toPx()),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                        style = stroke,
                    )
                }
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    color = labelColor,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
            )
        }
    }
}

@Composable
private fun OverlayIconAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(40.dp)
            .clip(CircleShape)
            .clickable { onClick() },
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(21.dp),
        )
    }
}


