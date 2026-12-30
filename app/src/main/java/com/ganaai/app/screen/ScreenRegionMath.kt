package com.ganaai.app.screen

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class SelectionMode {
    FULL_SCREEN,
    RECTANGLE,
    CIRCLE,
}

/**
 * Resolution- and rotation-independent normalized rectangle in [0f..1f].
 */
data class NormalizedRegion(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

data class PixelCropRect(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
)

/**
 * Pure-JVM geometry helpers for drag-rectangle and circle screen selection.
 */
object ScreenRegionMath {

    const val MIN_REGION_SIZE = 0.06f

    fun fromDragPoints(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        mode: SelectionMode,
    ): NormalizedRegion {
        val sx = startX.coerceIn(0f, 1f)
        val sy = startY.coerceIn(0f, 1f)
        val ex = endX.coerceIn(0f, 1f)
        val ey = endY.coerceIn(0f, 1f)

        return if (mode == SelectionMode.CIRCLE) {
            val radius = max(abs(ex - sx), abs(ey - sy)).coerceAtLeast(MIN_REGION_SIZE / 2f)
            val l = (sx - radius).coerceIn(0f, 1f)
            val t = (sy - radius).coerceIn(0f, 1f)
            val r = (sx + radius).coerceIn(0f, 1f)
            val b = (sy + radius).coerceIn(0f, 1f)
            ensureMinSpan(NormalizedRegion(l, t, r, b))
        } else {
            val l = min(sx, ex)
            val t = min(sy, ey)
            val r = max(sx, ex)
            val b = max(sy, ey)
            ensureMinSpan(NormalizedRegion(l, t, r, b))
        }
    }

    /**
     * Computes a normalized bounding box around a freehand circle/loop stroke.
     */
    fun fromStrokePoints(xs: List<Float>, ys: List<Float>): NormalizedRegion {
        if (xs.isEmpty() || ys.isEmpty()) {
            return NormalizedRegion(0.25f, 0.25f, 0.75f, 0.65f)
        }
        val minX = xs.min().coerceIn(0f, 1f)
        val maxX = xs.max().coerceIn(0f, 1f)
        val minY = ys.min().coerceIn(0f, 1f)
        val maxY = ys.max().coerceIn(0f, 1f)
        return ensureMinSpan(NormalizedRegion(minX, minY, maxX, maxY))
    }

    fun ensureMinSpan(region: NormalizedRegion): NormalizedRegion {
        var l = region.left.coerceIn(0f, 1f)
        var t = region.top.coerceIn(0f, 1f)
        var r = region.right.coerceIn(0f, 1f)
        var b = region.bottom.coerceIn(0f, 1f)

        if (r - l < MIN_REGION_SIZE) {
            val mid = (l + r) / 2f
            l = (mid - MIN_REGION_SIZE / 2f).coerceIn(0f, 1f - MIN_REGION_SIZE)
            r = (l + MIN_REGION_SIZE).coerceIn(0f, 1f)
        }
        if (b - t < MIN_REGION_SIZE) {
            val mid = (t + b) / 2f
            t = (mid - MIN_REGION_SIZE / 2f).coerceIn(0f, 1f - MIN_REGION_SIZE)
            b = (t + MIN_REGION_SIZE).coerceIn(0f, 1f)
        }
        return NormalizedRegion(l, t, r, b)
    }

    fun toPixelCropRect(
        region: NormalizedRegion,
        bitmapWidth: Int,
        bitmapHeight: Int,
    ): PixelCropRect {
        val safeW = bitmapWidth.coerceAtLeast(1)
        val safeH = bitmapHeight.coerceAtLeast(1)
        val clamped = ensureMinSpan(region)
        val x = (clamped.left * safeW).roundToInt().coerceIn(0, safeW - 1)
        val y = (clamped.top * safeH).roundToInt().coerceIn(0, safeH - 1)
        val rightPx = (clamped.right * safeW).roundToInt().coerceIn(x + 1, safeW)
        val bottomPx = (clamped.bottom * safeH).roundToInt().coerceIn(y + 1, safeH)
        return PixelCropRect(
            x = x,
            y = y,
            width = (rightPx - x).coerceAtLeast(1),
            height = (bottomPx - y).coerceAtLeast(1),
        )
    }
}
