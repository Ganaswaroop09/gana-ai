package com.ganaai.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.ganaai.app.R
import com.ganaai.app.ui.theme.DuckYellow
import com.ganaai.app.ui.theme.HelmetBlue
import com.ganaai.app.ui.theme.HelmetBlueSoft
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Exact pixel-faithful standing Pipo mascot composited from the cleaned reference layers.
 * Animates eyes (gaze), eyelids (irregular natural blinks), upper/lower beak (lip-sync),
 * subtle head/upper-body tilt & nods, and calm breathing while remaining standing in all states.
 */
@Composable
fun PipoMascot(
    size: Dp,
    state: PipoState,
    idleAnimationEnabled: Boolean,
    wordPulseCounter: Int,
    modifier: Modifier = Modifier,
) {
    val shellBitmap = ImageBitmap.imageResource(id = R.drawable.pipo_shell)
    val bodyBitmap = ImageBitmap.imageResource(id = R.drawable.pipo_body)
    val beakUpperBitmap = ImageBitmap.imageResource(id = R.drawable.pipo_beak_upper)
    val beakLowerBitmap = ImageBitmap.imageResource(id = R.drawable.pipo_beak_lower)

    val leftEyeClip = remember { Path().apply { addOval(Rect(-25.5f, -28.5f, 25.5f, 28.5f)) } }
    val rightEyeClip = remember { Path().apply { addOval(Rect(-24.5f, -28f, 24.5f, 28f)) } }
    val leftLash = remember { Path().apply { moveTo(-25f, 0f); quadraticTo(0f, 7f, 25f, 0f) } }
    val rightLash = remember { Path().apply { moveTo(-24f, 0f); quadraticTo(0f, 7f, 24f, 0f) } }

    // Ambient halo & subtle thought-bubble float
    val haloTransition = rememberInfiniteTransition(label = "pipo_halo_loop")
    val haloPulse by haloTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "halo_pulse",
    )

    // Real-time independent animation channels (NO sitting state!)
    var bodyTilt by remember { mutableFloatStateOf(0f) }
    var headBobY by remember { mutableFloatStateOf(0f) }
    var breatheScaleY by remember { mutableFloatStateOf(1f) }
    var eyeX by remember { mutableFloatStateOf(0f) }
    var eyeY by remember { mutableFloatStateOf(0f) }
    var blink by remember { mutableFloatStateOf(0f) }
    var beakOpen by remember { mutableFloatStateOf(0f) }
    var frameTick by remember { mutableLongStateOf(0L) }

    // Natural irregular blink & glance timers
    var nextBlinkMs by remember { mutableLongStateOf(1800L) }
    var blinkStartMs by remember { mutableLongStateOf(-1L) }
    var blinkDurationMs by remember { mutableLongStateOf(185L) }
    var pendingDoubleBlink by remember { mutableStateOf(false) }

    var nextGlanceMs by remember { mutableLongStateOf(2400L) }
    var glanceReturnMs by remember { mutableLongStateOf(0L) }
    var glanceTargetX by remember { mutableFloatStateOf(0f) }
    var glanceTargetY by remember { mutableFloatStateOf(0f) }
    var speakStartMs by remember { mutableLongStateOf(0L) }
    var wordBoost by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(wordPulseCounter) {
        if (wordPulseCounter > 0 && state == PipoState.SPEAKING) {
            wordBoost = 0.25f
        }
    }

    LaunchedEffect(state) {
        val nowMs = System.nanoTime() / 1_000_000L
        if (state == PipoState.SPEAKING) {
            speakStartMs = nowMs
        }
        if (state == PipoState.IDLE) {
            glanceTargetX = 0f
            glanceTargetY = 0f
            glanceReturnMs = 0L
            nextGlanceMs = nowMs + Random.nextLong(2000L, 3800L)
        }
    }

    LaunchedEffect(state, idleAnimationEnabled) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { nanos ->
                if (lastNanos == 0L) lastNanos = nanos
                val dt = ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastNanos = nanos
                val nowMs = nanos / 1_000_000L
                val sec = nowMs / 1000f

                val k = 1f - exp(-dt * 8.5f)
                val kFast = 1f - exp(-dt * 22f)
                val kEye = 1f - exp(-dt * 10f)

                // Irregular natural blinking (with occasional quick double-blink)
                val allowBlink = idleAnimationEnabled || state != PipoState.IDLE
                if (allowBlink && blinkStartMs < 0L && nowMs >= nextBlinkMs) {
                    blinkStartMs = nowMs
                    blinkDurationMs = Random.nextLong(165L, 220L)
                    pendingDoubleBlink = Random.nextFloat() < 0.22f
                }
                var targetBlink = 0f
                if (blinkStartMs >= 0L) {
                    val p = (nowMs - blinkStartMs).toFloat() / blinkDurationMs.toFloat()
                    if (p >= 1f) {
                        blinkStartMs = -1L
                        nextBlinkMs = if (pendingDoubleBlink) {
                            nowMs + 150L
                        } else if (state == PipoState.THINKING) {
                            nowMs + 2400L
                        } else {
                            nowMs + Random.nextLong(2100L, 5300L)
                        }
                        pendingDoubleBlink = false
                    } else {
                        targetBlink = if (p < 0.45f) p / 0.45f else (1f - p) / 0.55f
                    }
                }
                blink = lerpF(blink, targetBlink, kFast)
                wordBoost = lerpF(wordBoost, 0f, 1f - exp(-dt * 10f))

                var targetTilt = 0f
                var targetBobY = 0f
                var targetScaleY = 1f
                var targetEyeX = 0f
                var targetEyeY = 0f
                var targetBeakOpen = 0f

                when (state) {
                    PipoState.IDLE -> {
                        if (idleAnimationEnabled) {
                            val b = sin(sec * 2.15f)
                            targetScaleY = 1f + b * 0.017f
                            targetBobY = b * -1.8f

                            if (nowMs >= nextGlanceMs && glanceReturnMs == 0L) {
                                val dir = if (Random.nextBoolean()) -1f else 1f
                                glanceTargetX = dir * (0.70f + Random.nextFloat() * 0.25f)
                                glanceTargetY = (Random.nextFloat() - 0.5f) * 0.16f
                                glanceReturnMs = nowMs + Random.nextLong(950L, 1850L)
                            }
                            if (glanceReturnMs > 0L && nowMs >= glanceReturnMs) {
                                glanceTargetX = 0f
                                glanceTargetY = 0f
                                glanceReturnMs = 0L
                                nextGlanceMs = nowMs + Random.nextLong(2600L, 5400L)
                            }
                            targetEyeX = glanceTargetX
                            targetEyeY = glanceTargetY
                            targetTilt = glanceTargetX * 2.0f
                        }
                    }

                    PipoState.LISTENING -> {
                        val b = sin(sec * 2.8f)
                        targetScaleY = 1f + b * 0.014f
                        targetTilt = -4.6f + sin(sec * 1.9f) * 0.8f
                        targetBobY = -2.5f
                        targetEyeX = 0f
                        targetEyeY = -0.05f
                    }

                    PipoState.THINKING -> {
                        val b = sin(sec * 1.9f)
                        targetScaleY = 1f + b * 0.012f
                        targetTilt = 3.8f
                        targetBobY = -2f + b * -1.2f
                        targetEyeX = 0.30f
                        targetEyeY = -0.82f
                    }

                    PipoState.SPEAKING -> {
                        val elapsedSec = ((nowMs - speakStartMs) / 1000f).coerceAtLeast(0f)
                        val loopSec = elapsedSec % 4.0f
                        val b = sin(sec * 3.1f)
                        targetBeakOpen = min(1f, sampleSpeechEnvelope(loopSec) + wordBoost)
                        targetScaleY = 1f + b * 0.015f + targetBeakOpen * 0.008f
                        targetTilt = sin(sec * 3.6f) * 3.2f - targetBeakOpen * 1.1f
                        targetBobY = sin(sec * 6.8f) * 2.2f - targetBeakOpen * 2.8f
                        targetEyeX = sin(sec * 1.4f) * 0.20f
                        targetEyeY = -0.05f
                    }
                }

                bodyTilt = lerpF(bodyTilt, targetTilt, k)
                headBobY = lerpF(headBobY, targetBobY, k)
                breatheScaleY = lerpF(breatheScaleY, targetScaleY, k)
                eyeX = lerpF(eyeX, targetEyeX, kEye)
                eyeY = lerpF(eyeY, targetEyeY, kEye)
                beakOpen = lerpF(beakOpen, targetBeakOpen, 1f - exp(-dt * 24f))
                frameTick = nanos
            }
        }
    }

    val haloScale = when (state) {
        PipoState.LISTENING -> 1.02f + haloPulse * 0.07f
        PipoState.SPEAKING -> 1.01f + haloPulse * 0.05f
        PipoState.THINKING -> 0.99f + haloPulse * 0.03f
        PipoState.IDLE -> 0.97f + haloPulse * 0.03f
    }

    val semanticsLabel = when (state) {
        PipoState.IDLE -> "Pipo standing on his blue eggshell, blinking and breathing"
        PipoState.LISTENING -> "Pipo standing and listening attentively with tilted head"
        PipoState.THINKING -> "Pipo standing and looking upward while thinking"
        PipoState.SPEAKING -> "Pipo standing and speaking"
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size * 1.12f)
            .semantics { contentDescription = semanticsLabel },
    ) {
        // Soft luminous radial halo behind Pipo
        Box(
            modifier = Modifier
                .size(size * 0.94f)
                .scale(haloScale)
                .background(
                    brush = Brush.radialGradient(
                        colors = when (state) {
                            PipoState.LISTENING, PipoState.SPEAKING -> listOf(
                                DuckYellow.copy(alpha = 0.52f),
                                HelmetBlueSoft.copy(alpha = 0.54f),
                                Color.Transparent,
                            )
                            PipoState.THINKING -> listOf(
                                HelmetBlueSoft.copy(alpha = 0.56f),
                                DuckYellow.copy(alpha = 0.38f),
                                Color.Transparent,
                            )
                            PipoState.IDLE -> listOf(
                                DuckYellow.copy(alpha = 0.38f),
                                HelmetBlueSoft.copy(alpha = 0.34f),
                                Color.Transparent,
                            )
                        },
                    ),
                    shape = CircleShape,
                ),
        )

        // Subtle outer listening ring while listening
        if (state == PipoState.LISTENING) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    color = HelmetBlue.copy(alpha = 0.24f - haloPulse * 0.08f),
                    radius = this.size.minDimension * (0.45f + haloPulse * 0.03f),
                    center = center,
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }

        // Subtle floating thought dots while Thinking
        if (state == PipoState.THINKING) {
            Canvas(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-size * 0.06f), y = size * 0.05f - (haloPulse * 5f).dp)
                    .size(width = 54.dp, height = 40.dp),
            ) {
                val stroke = Stroke(width = 1.5.dp.toPx())
                drawCircle(Color.White.copy(alpha = 0.92f), radius = 4.5.dp.toPx(), center = Offset(10.dp.toPx(), 30.dp.toPx()))
                drawCircle(HelmetBlue.copy(alpha = 0.35f), radius = 4.5.dp.toPx(), center = Offset(10.dp.toPx(), 30.dp.toPx()), style = stroke)

                drawCircle(Color.White.copy(alpha = 0.94f), radius = 7.dp.toPx(), center = Offset(23.dp.toPx(), 20.dp.toPx()))
                drawCircle(HelmetBlue.copy(alpha = 0.35f), radius = 7.dp.toPx(), center = Offset(23.dp.toPx(), 20.dp.toPx()), style = stroke)

                drawOval(Color.White.copy(alpha = 0.96f), topLeft = Offset(28.dp.toPx(), 3.dp.toPx()), size = Size(24.dp.toPx(), 16.dp.toPx()))
                drawOval(HelmetBlue.copy(alpha = 0.35f), topLeft = Offset(28.dp.toPx(), 3.dp.toPx()), size = Size(24.dp.toPx(), 16.dp.toPx()), style = stroke)

                drawCircle(HelmetBlue, radius = 1.6.dp.toPx(), center = Offset(35.dp.toPx(), 11.dp.toPx()))
                drawCircle(HelmetBlue, radius = 1.6.dp.toPx(), center = Offset(40.dp.toPx(), 11.dp.toPx()))
                drawCircle(HelmetBlue, radius = 1.6.dp.toPx(), center = Offset(45.dp.toPx(), 11.dp.toPx()))
            }
        }

        // Exact image-backed standing Pipo rig
        Canvas(modifier = Modifier.size(size)) {
            @Suppress("UNUSED_EXPRESSION")
            frameTick

            val unit = this.size.minDimension / 1000f
            scale(scale = unit, pivot = Offset.Zero) {
                drawStandingPipo(
                    shellBitmap = shellBitmap,
                    bodyBitmap = bodyBitmap,
                    beakUpperBitmap = beakUpperBitmap,
                    beakLowerBitmap = beakLowerBitmap,
                    leftEyeClip = leftEyeClip,
                    rightEyeClip = rightEyeClip,
                    leftLash = leftLash,
                    rightLash = rightLash,
                    bodyTilt = bodyTilt,
                    headBobY = headBobY,
                    breatheScaleY = breatheScaleY,
                    eyeX = eyeX,
                    eyeY = eyeY,
                    blink = blink,
                    beakOpen = beakOpen,
                )
            }
        }
    }
}

private fun DrawScope.drawStandingPipo(
    shellBitmap: ImageBitmap,
    bodyBitmap: ImageBitmap,
    beakUpperBitmap: ImageBitmap,
    beakLowerBitmap: ImageBitmap,
    leftEyeClip: Path,
    rightEyeClip: Path,
    leftLash: Path,
    rightLash: Path,
    bodyTilt: Float,
    headBobY: Float,
    breatheScaleY: Float,
    eyeX: Float,
    eyeY: Float,
    blink: Float,
    beakOpen: Float,
) {
    val fullDst = IntSize(1000, 1000)

    // 1. Grounded elliptical shadow directly beneath the blue eggshell
    drawOval(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFF1F4E79).copy(alpha = 0.28f),
                Color(0xFF1F4E79).copy(alpha = 0.11f),
                Color.Transparent,
            ),
            center = Offset(500f, 956f),
            radius = 230f,
        ),
        topLeft = Offset(270f, 922f),
        size = Size(460f, 68f),
    )

    // 2. Firmly planted blue cracked eggshell (never sits or shifts)
    drawImage(
        image = shellBitmap,
        dstOffset = IntOffset.Zero,
        dstSize = fullDst,
    )

    // 3. Standing Pipo body + live eyes + articulated original beak (pivoted at shell dome)
    withTransform({
        translate(left = 0f, top = headBobY)
        rotate(degrees = bodyTilt, pivot = Offset(500f, 635f))
        scale(scaleX = 1f, scaleY = breatheScaleY, pivot = Offset(500f, 605f))
    }) {
        // Cleaned original character artwork (exact proportions, crest, wings, legs, feet)
        drawImage(
            image = bodyBitmap,
            dstOffset = IntOffset.Zero,
            dstSize = fullDst,
        )

        // Exact color-matched yellow skin for eyelids
        val skinColor = Color(0xFFFDFD7C)
        val eyeGrad = Brush.radialGradient(
            colors = listOf(Color(0xFF7D381F), Color(0xFF31130C), Color(0xFF1B0805)),
            center = Offset(0f, 12f),
            radius = 35f,
        )

        // Left Eye (center 413, 183)
        drawAnimatedEye(
            cx = 413f,
            cy = 183f,
            rx = 25.5f,
            ry = 28.5f,
            clip = leftEyeClip,
            lash = leftLash,
            eyeGrad = eyeGrad,
            skinColor = skinColor,
            eyeX = eyeX,
            eyeY = eyeY,
            blink = blink,
        )

        // Right Eye (center 589, 182.5)
        drawAnimatedEye(
            cx = 589f,
            cy = 182.5f,
            rx = 24.5f,
            ry = 28f,
            clip = rightEyeClip,
            lash = rightLash,
            eyeGrad = eyeGrad,
            skinColor = skinColor,
            eyeX = eyeX,
            eyeY = eyeY,
            blink = blink,
        )

        // Articulated original upper & lower beak sprites (448, 178 -> 108x68)
        if (beakOpen > 0.06f) {
            val mAlpha = (beakOpen * 1.45f).coerceIn(0f, 1f)
            withTransform({
                translate(left = 502f, top = 214f)
                scale(scaleX = 1f, scaleY = 0.42f + beakOpen * 0.98f, pivot = Offset.Zero)
            }) {
                drawOval(
                    color = Color(0xFF5B1B13),
                    alpha = mAlpha,
                    topLeft = Offset(-32f, -12f),
                    size = Size(64f, 30f),
                )
                drawOval(
                    color = Color(0xFFFF7C79),
                    alpha = mAlpha,
                    topLeft = Offset(-18f, 3f),
                    size = Size(36f, 15f),
                )
            }
        }

        // Lower original beak drops smoothly down when speaking
        withTransform({
            translate(top = beakOpen * 15f)
            rotate(degrees = beakOpen * 7.5f, pivot = Offset(502f, 214f))
        }) {
            drawImage(
                image = beakLowerBitmap,
                dstOffset = IntOffset(448, 178),
                dstSize = IntSize(108, 68),
            )
        }

        // Upper original beak lifts smoothly up when speaking
        withTransform({
            translate(top = -beakOpen * 10.5f)
            rotate(degrees = -beakOpen * 6f, pivot = Offset(502f, 214f))
        }) {
            drawImage(
                image = beakUpperBitmap,
                dstOffset = IntOffset(448, 178),
                dstSize = IntSize(108, 68),
            )
        }
    }
}

private fun DrawScope.drawAnimatedEye(
    cx: Float,
    cy: Float,
    rx: Float,
    ry: Float,
    clip: Path,
    lash: Path,
    eyeGrad: Brush,
    skinColor: Color,
    eyeX: Float,
    eyeY: Float,
    blink: Float,
) {
    withTransform({ translate(left = cx, top = cy) }) {
        // Dark brown eye background (stays fixed inside original socket)
        drawOval(brush = eyeGrad, topLeft = Offset(-rx, -ry), size = Size(rx * 2f, ry * 2f))

        clipPath(clip) {
            // Gliding mahogany inner iris glow + crisp white sparkle highlight
            withTransform({ translate(left = eyeX * 7.5f, top = eyeY * 10.5f) }) {
                drawOval(
                    color = Color(0xFF7D381F),
                    alpha = 0.78f,
                    topLeft = Offset(-rx * 0.62f, ry * 0.08f),
                    size = Size(rx * 1.24f, ry * 0.85f),
                )
                drawCircle(
                    color = Color.White,
                    radius = rx * 0.36f,
                    center = Offset(-rx * 0.24f, -ry * 0.34f),
                )
            }

            // Upper & lower eyelids matching Pipo's exact canary-yellow face
            drawRect(
                color = skinColor,
                topLeft = Offset(-rx - 4f, -ry - ry * 2f + blink * (ry * 2.15f)),
                size = Size((rx + 4f) * 2f, ry * 2f),
            )
            drawRect(
                color = skinColor,
                topLeft = Offset(-rx - 4f, ry - blink * (ry * 0.90f)),
                size = Size((rx + 4f) * 2f, ry * 1.2f),
            )

            // Crisp curved closed lash line near peak blink
            if (blink > 0.58f) {
                val lashAlpha = ((blink - 0.58f) / 0.42f).coerceIn(0f, 1f)
                withTransform({ translate(top = -ry * 0.1f + blink * (ry * 0.32f)) }) {
                    drawPath(
                        path = lash,
                        color = Color(0xFF2B140C),
                        alpha = lashAlpha,
                        style = Stroke(width = 3.6f, cap = StrokeCap.Round),
                    )
                }
            }
        }

        // Crisp subtle eye rim ink
        drawOval(
            color = Color(0xFF250D07),
            topLeft = Offset(-rx, -ry),
            size = Size(rx * 2f, ry * 2f),
            style = Stroke(width = 2.0f),
        )
    }
}

private fun sampleSpeechEnvelope(t: Float): Float {
    if ((t in 0.62f..0.85f) || (t in 1.62f..1.88f) || (t in 2.82f..3.08f)) {
        return 0.04f
    }
    val syl = max(0f, sin(t * 16.5f) * 0.55f + 0.45f)
    val mod = 0.55f + 0.45f * sin(t * 5.2f + 0.4f)
    val fadeOut = min(1f, (4.0f - t) / 0.25f).coerceAtLeast(0f)
    return (syl * mod * fadeOut).coerceIn(0f, 1f)
}

private fun lerpF(a: Float, b: Float, k: Float): Float = a + (b - a) * k
