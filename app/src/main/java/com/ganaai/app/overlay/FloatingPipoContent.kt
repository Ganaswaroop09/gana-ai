package com.ganaai.app.overlay

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.ScreenshotMonitor
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.ganaai.app.R
import com.ganaai.app.ui.components.PipoMascot
import com.ganaai.app.ui.components.PipoState
import com.ganaai.app.ui.theme.BeakOrange
import com.ganaai.app.ui.theme.DuckYellowSoft
import com.ganaai.app.ui.theme.HelmetBlue
import com.ganaai.app.ui.theme.HelmetBlueDark
import com.ganaai.app.ui.theme.HelmetBlueSoft
import com.ganaai.app.ui.theme.InkNavy
import com.ganaai.app.ui.theme.SoftDivider
import com.ganaai.app.ui.theme.SurfaceWhite
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val RadialAccentRed = Color(0xFFD93025)

/**
 * Floating Pipo bubble + semicircular radial menu / live voice status bubble.
 * Automatically orients the semicircle rightward when docked on the left edge,
 * and leftward when docked on the right edge.
 * When [isStandby] is true, Pipo renders as a static image with zero animations running.
 */
@Composable
fun FloatingPipoContent(
    pipoSize: Dp,
    pipoState: PipoState,
    isStandby: Boolean,
    idleAnimationEnabled: Boolean,
    wordPulseCounter: Int,
    statusText: String?,
    isMenuOpen: Boolean,
    isDockedLeft: Boolean,
    isMicOn: Boolean = false,
    onVoiceAssistantClick: () -> Unit,
    onAskAboutScreenClick: () -> Unit,
    onCancelMenuClick: () -> Unit,
    onDismissPipoClick: () -> Unit,
    onDismissStatusClick: () -> Unit,
) {
    val showStatusBubble = !isMenuOpen && !statusText.isNullOrBlank()

    if (isMenuOpen) {
        FloatingPipoRadialMenu(
            pipoSize = pipoSize,
            pipoState = pipoState,
            isStandby = isStandby,
            idleAnimationEnabled = idleAnimationEnabled,
            wordPulseCounter = wordPulseCounter,
            isDockedLeft = isDockedLeft,
            isMicOn = isMicOn,
            onVoiceAssistantClick = onVoiceAssistantClick,
            onAskAboutScreenClick = onAskAboutScreenClick,
            onCancelMenuClick = onCancelMenuClick,
            onDismissPipoClick = onDismissPipoClick,
        )
        return
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.padding(4.dp),
    ) {
        if (!isDockedLeft && showStatusBubble) {
            FloatingStatusBubble(
                pipoState = pipoState,
                text = statusText.orEmpty(),
                onDismissClick = onDismissStatusClick,
            )
        }

        FloatingPipoBubble(
            size = pipoSize,
            pipoState = pipoState,
            isStandby = isStandby,
            isMicOn = isMicOn,
            idleAnimationEnabled = idleAnimationEnabled,
            wordPulseCounter = wordPulseCounter,
        )

        if (isDockedLeft && showStatusBubble) {
            FloatingStatusBubble(
                pipoState = pipoState,
                text = statusText.orEmpty(),
                onDismissClick = onDismissStatusClick,
            )
        }
    }
}

private data class RadialActionItem(
    val icon: ImageVector,
    val contentDescription: String,
    val angleOffsetDeg: Float,
    val onClick: () -> Unit,
)

/**
 * Semicircular arrangement of independent floating action buttons around Pipo.
 * - No background arc, ring, blur, or translucent panel behind the buttons.
 * - Circular white action buttons with crisp red icons evenly spaced along the semicircle.
 * - Clearly visible X close button near Pipo to close the menu into Standby Mode.
 * - Smooth spring/tween fan-out animation on open.
 * - Flips automatically depending on [isDockedLeft] so buttons stay inside screen bounds.
 */
@Composable
private fun FloatingPipoRadialMenu(
    pipoSize: Dp,
    pipoState: PipoState,
    isStandby: Boolean,
    idleAnimationEnabled: Boolean,
    wordPulseCounter: Int,
    isDockedLeft: Boolean,
    isMicOn: Boolean = false,
    onVoiceAssistantClick: () -> Unit,
    onAskAboutScreenClick: () -> Unit,
    onCancelMenuClick: () -> Unit,
    onDismissPipoClick: () -> Unit,
) {
    val density = LocalDensity.current

    // Trigger smooth fan-out animation as soon as the menu composes
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        expanded = true
    }

    val fadeProgress by animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "radial_fade_progress",
    )
    val fanProgress by animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "radial_fan_progress",
    )

    val safePipoSize = pipoSize.coerceIn(72.dp, 120.dp)
    val actionBtnSize = 46.dp
    // Guarantee generous gap from Pipo and between all 4 evenly spaced buttons (46° chord gap).
    val orbitRadius = (safePipoSize * 0.5f + 56.dp).coerceIn(92.dp, 114.dp)
    val outerEdgePad = 14.dp

    val menuWidth = (safePipoSize * 0.5f) + orbitRadius + (actionBtnSize * 0.5f) + outerEdgePad
    val menuHeight = (orbitRadius + actionBtnSize * 0.5f + outerEdgePad) * 2f

    // Center of the semicircle: Pipo sits flush on the docked edge
    val centerX = if (isDockedLeft) safePipoSize * 0.5f + 4.dp else menuWidth - (safePipoSize * 0.5f + 4.dp)
    val centerY = menuHeight * 0.5f

    val centerXPx = with(density) { centerX.toPx() }
    val centerYPx = with(density) { centerY.toPx() }
    val orbitPx = with(density) { orbitRadius.toPx() }
    val actionHalfPx = with(density) { (actionBtnSize * 0.5f).toPx() }
    val pipoHalfPx = with(density) { (safePipoSize * 0.5f).toPx() }

    val actions = listOf(
        RadialActionItem(
            icon = Icons.Rounded.Mic,
            contentDescription = stringResource(id = R.string.menu_voice_assistant),
            angleOffsetDeg = -69f,
            onClick = onVoiceAssistantClick,
        ),
        RadialActionItem(
            icon = Icons.Rounded.ScreenshotMonitor,
            contentDescription = stringResource(id = R.string.menu_ask_about_screen),
            angleOffsetDeg = -23f,
            onClick = onAskAboutScreenClick,
        ),
        RadialActionItem(
            icon = Icons.Rounded.PowerSettingsNew,
            contentDescription = stringResource(id = R.string.menu_dismiss_pipo),
            angleOffsetDeg = 23f,
            onClick = onDismissPipoClick,
        ),
        RadialActionItem(
            icon = Icons.Rounded.Close,
            contentDescription = stringResource(id = R.string.menu_cancel),
            angleOffsetDeg = 69f,
            onClick = onCancelMenuClick,
        ),
    )

    // Base direction: 0° = rightward semicircle when docked left, 180° = leftward semicircle when docked right
    val baseAngleDeg = if (isDockedLeft) 0f else 180f

    Box(
        modifier = Modifier
            .width(menuWidth)
            .height(menuHeight),
    ) {
        // 4 independent white circular buttons with red icons evenly spaced along the semicircle
        actions.forEach { item ->
            val angleRad = Math.toRadians((baseAngleDeg + item.angleOffsetDeg).toDouble())
            val currentRadius = orbitPx * fanProgress
            val x = (centerXPx + cos(angleRad) * currentRadius - actionHalfPx).roundToInt()
            val y = (centerYPx + sin(angleRad) * currentRadius - actionHalfPx).roundToInt()

            RadialIconButton(
                icon = item.icon,
                contentDescription = item.contentDescription,
                size = actionBtnSize,
                iconTint = RadialAccentRed,
                onClick = item.onClick,
                modifier = Modifier
                    .offset { IntOffset(x, y) }
                    .scale(0.45f + 0.55f * fanProgress)
                    .alpha(fadeProgress.coerceIn(0f, 1f)),
            )
        }

        // Separate central floating Pipo hub anchored on the docked edge
        Box(
            modifier = Modifier.offset {
                IntOffset(
                    x = (centerXPx - pipoHalfPx).roundToInt(),
                    y = (centerYPx - pipoHalfPx).roundToInt(),
                )
            },
        ) {
            FloatingPipoBubble(
                size = safePipoSize,
                pipoState = pipoState,
                isStandby = isStandby,
                isMicOn = isMicOn,
                idleAnimationEnabled = idleAnimationEnabled,
                wordPulseCounter = wordPulseCounter,
            )
        }
    }
}

@Composable
private fun RadialIconButton(
    icon: ImageVector,
    contentDescription: String,
    size: Dp,
    iconTint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    borderColor: Color = Color(0x1F1A3047),
    iconSize: Dp = 22.dp,
) {
    Surface(
        shape = CircleShape,
        color = SurfaceWhite,
        border = BorderStroke(1.25.dp, borderColor),
        shadowElevation = 6.dp,
        modifier = modifier
            .size(size)
            .semantics { this.contentDescription = contentDescription }
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

/**
 * Self-contained floating mascot badge.
 * Renders a completely static image in standby mode to stop all animations and save battery.
 * To swap artwork later, update this composable.
 */
@Composable
private fun FloatingPipoBubble(
    size: Dp,
    pipoState: PipoState,
    isStandby: Boolean,
    isMicOn: Boolean = false,
    idleAnimationEnabled: Boolean,
    wordPulseCounter: Int,
) {
    val borderColor = when {
        isMicOn && pipoState == PipoState.SPEAKING -> BeakOrange
        isMicOn -> HelmetBlue
        isStandby -> SurfaceWhite.copy(alpha = 0.85f)
        pipoState == PipoState.LISTENING -> HelmetBlue
        pipoState == PipoState.SPEAKING -> BeakOrange
        pipoState == PipoState.THINKING -> HelmetBlueDark
        else -> SurfaceWhite
    }

    Box(modifier = Modifier.size(size)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(size)
                .shadow(
                    elevation = if (isStandby || pipoState == PipoState.IDLE) 8.dp else 14.dp,
                    shape = CircleShape,
                    ambientColor = Color(0x401F4E79),
                    spotColor = Color(0x401F4E79),
                )
                .clip(CircleShape)
                .background(
                    brush = Brush.verticalGradient(
                        colors = when {
                            isMicOn && pipoState == PipoState.SPEAKING -> listOf(Color(0xFFFFF1E4), DuckYellowSoft)
                            isMicOn -> listOf(HelmetBlueSoft, Color(0xFFF3FBFF))
                            isStandby -> listOf(Color(0xFFEAF7FF), DuckYellowSoft.copy(alpha = 0.86f))
                            pipoState == PipoState.LISTENING -> listOf(HelmetBlueSoft, Color(0xFFF3FBFF))
                            pipoState == PipoState.SPEAKING -> listOf(Color(0xFFFFF1E4), DuckYellowSoft)
                            else -> listOf(Color(0xFFEAF7FF), DuckYellowSoft.copy(alpha = 0.94f))
                        },
                    ),
                )
                .border(
                    width = if (isStandby && !isMicOn) 2.5.dp else 3.dp,
                    color = borderColor,
                    shape = CircleShape,
                ),
        ) {
            if (isStandby) {
                Image(
                    painter = painterResource(id = R.drawable.pipo_idle),
                    contentDescription = stringResource(id = R.string.pipo_content_description),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(size * 0.80f),
                )
            } else {
                PipoMascot(
                    size = size * 0.80f,
                    state = pipoState,
                    idleAnimationEnabled = idleAnimationEnabled,
                    wordPulseCounter = wordPulseCounter,
                )
            }
        }

        // Clear Mic ON/OFF indicator badge
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(22.dp)
                .clip(CircleShape)
                .background(if (isMicOn) HelmetBlue else Color(0xFF6B7C93))
                .border(1.5.dp, SurfaceWhite, CircleShape)
                .semantics {
                    contentDescription = if (isMicOn) "Microphone ON" else "Microphone OFF"
                },
        ) {
            Icon(
                imageVector = if (isMicOn) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                contentDescription = null,
                tint = SurfaceWhite,
                modifier = Modifier.size(12.dp),
            )
        }
    }
}

@Composable
private fun FloatingStatusBubble(
    pipoState: PipoState,
    text: String,
    onDismissClick: () -> Unit,
) {
    val (accentBg, accentTint) = when (pipoState) {
        PipoState.LISTENING -> HelmetBlueSoft to HelmetBlue
        PipoState.SPEAKING -> Color(0xFFFFEFE3) to BeakOrange
        else -> Color(0xFFF1F6FA) to HelmetBlueDark
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = SurfaceWhite.copy(alpha = 0.97f),
        border = BorderStroke(1.dp, SoftDivider),
        shadowElevation = 8.dp,
        modifier = Modifier
            .widthIn(min = 140.dp, max = 236.dp)
            .clickable(onClick = onDismissClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(accentBg),
            ) {
                Icon(
                    imageVector = if (pipoState == PipoState.LISTENING) {
                        Icons.Rounded.Mic
                    } else {
                        Icons.Rounded.GraphicEq
                    },
                    contentDescription = null,
                    tint = accentTint,
                    modifier = Modifier.size(16.dp),
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = InkNavy,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}
