package com.ganaai.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.ganaai.app.R
import com.ganaai.app.ui.theme.BeakOrange
import com.ganaai.app.ui.theme.BeakOrangeDeep
import com.ganaai.app.ui.theme.BeakOrangeGlow
import com.ganaai.app.ui.theme.HelmetBlue
import com.ganaai.app.ui.theme.SurfaceWhite

/**
 * Large tactile microphone button styled with Pipo's warm orange beak palette.
 * Tapping toggles visual state only (no voice recognition implemented yet).
 */
@Composable
fun MicrophoneButton(
    isActivePreview: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val pressScale by animateFloatAsState(
        targetValue = when {
            isPressed -> 0.92f
            isActivePreview -> 1.05f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 400f),
        label = "mic_press_scale",
    )

    val rippleTransition = rememberInfiniteTransition(label = "mic_ripple")
    val wave1 by rippleTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wave1",
    )
    val wave2 by rippleTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, delayMillis = 800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wave2",
    )

    val buttonSize = 92.dp
    val containerSize = 148.dp

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(containerSize),
    ) {
        // Expanding concentric rings during active UI-only preview
        if (isActivePreview) {
            Canvas(modifier = Modifier.size(containerSize)) {
                val minR = (buttonSize / 2).toPx()
                val maxR = size.minDimension / 2f

                val r1 = minR + (maxR - minR) * wave1
                drawCircle(
                    color = HelmetBlue.copy(alpha = (1f - wave1) * 0.42f),
                    radius = r1,
                    style = Stroke(width = 3.dp.toPx()),
                )

                val r2 = minR + (maxR - minR) * wave2
                drawCircle(
                    color = BeakOrange.copy(alpha = (1f - wave2) * 0.35f),
                    radius = r2,
                    style = Stroke(width = 2.5.dp.toPx()),
                )
            }
        } else {
            // Soft calm halo ring in idle state
            Box(
                modifier = Modifier
                    .size(116.dp)
                    .background(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                BeakOrangeGlow.copy(alpha = 0.24f),
                                Color.Transparent,
                            ),
                        ),
                        shape = CircleShape,
                    )
                    .border(
                        width = 1.5.dp,
                        color = SurfaceWhite.copy(alpha = 0.72f),
                        shape = CircleShape,
                    ),
            )
        }

        // Main circular button
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(buttonSize)
                .scale(pressScale)
                .shadow(
                    elevation = if (isActivePreview) 16.dp else 12.dp,
                    shape = CircleShape,
                    ambientColor = if (isActivePreview) HelmetBlue else BeakOrangeDeep,
                    spotColor = if (isActivePreview) HelmetBlue else BeakOrangeDeep,
                )
                .clip(CircleShape)
                .background(
                    brush = if (isActivePreview) {
                        Brush.verticalGradient(
                            colors = listOf(Color(0xFF4CA0E8), Color(0xFF2870B5)),
                        )
                    } else {
                        Brush.verticalGradient(
                            colors = listOf(Color(0xFFFF9F4D), BeakOrangeDeep),
                        )
                    },
                )
                .border(
                    width = 3.dp,
                    color = SurfaceWhite.copy(alpha = 0.85f),
                    shape = CircleShape,
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(bounded = true, color = SurfaceWhite),
                    role = Role.Button,
                    onClickLabel = stringResource(id = R.string.tap_to_talk),
                    onClick = onClick,
                ),
        ) {
            Icon(
                imageVector = Icons.Rounded.Mic,
                contentDescription = stringResource(id = R.string.mic_content_description),
                tint = SurfaceWhite,
                modifier = Modifier.size(40.dp),
            )
        }
    }
}
