package com.ganaai.app.screen

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.util.Base64
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface ScreenCaptureState {
    data object Idle : ScreenCaptureState
    data object Capturing : ScreenCaptureState
    data class PreviewReady(
        val bitmap: Bitmap,
        val sourceAppLabel: String? = null,
        val sourcePackage: String? = null,
        val capturedAtMs: Long = System.currentTimeMillis(),
    ) : ScreenCaptureState

    data class Error(val message: String) : ScreenCaptureState
}

/**
 * Strictly in-memory holder for the single captured screenshot frame.
 * Never persists screenshots to disk, Room, SharedPreferences, or Firestore.
 * Supports holding the captured frame across follow-up questions in the current session
 * until the user clears context, recaptures, stops capture, or leaves the screen.
 */
object ScreenFrameBuffer {
    private val _state = MutableStateFlow<ScreenCaptureState>(ScreenCaptureState.Idle)
    val state: StateFlow<ScreenCaptureState> = _state.asStateFlow()

    @Volatile
    private var currentBitmap: Bitmap? = null

    fun setCapturing() {
        clearBitmapOnly()
        _state.value = ScreenCaptureState.Capturing
    }

    fun setPreview(
        bitmap: Bitmap,
        sourceAppLabel: String? = null,
        sourcePackage: String? = null,
    ) {
        clearBitmapOnly()
        currentBitmap = bitmap
        _state.value = ScreenCaptureState.PreviewReady(
            bitmap = bitmap,
            sourceAppLabel = sourceAppLabel,
            sourcePackage = sourcePackage,
            capturedAtMs = System.currentTimeMillis(),
        )
    }

    fun setError(message: String) {
        clearBitmapOnly()
        _state.value = ScreenCaptureState.Error(message)
    }

    fun clear() {
        clearBitmapOnly()
        _state.value = ScreenCaptureState.Idle
    }

    fun hasActiveBitmap(): Boolean {
        val bmp = currentBitmap ?: return false
        return !bmp.isRecycled
    }

    /**
     * Produces a cropped preview thumbnail for rectangle or circle selection.
     * Caller owns the returned Bitmap when non-null (unless equal to [currentBitmap]).
     */
    fun createSelectionCrop(
        region: NormalizedRegion,
        isCircle: Boolean,
    ): Bitmap? {
        val source = currentBitmap ?: return null
        if (source.isRecycled) return null
        val crop = ScreenRegionMath.toPixelCropRect(region, source.width, source.height)
        val rectBitmap = try {
            Bitmap.createBitmap(source, crop.x, crop.y, crop.width, crop.height)
        } catch (_: Exception) {
            return null
        }
        if (!isCircle) return rectBitmap

        return try {
            val out = Bitmap.createBitmap(rectBitmap.width, rectBitmap.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val path = Path().apply {
                addOval(
                    0f,
                    0f,
                    rectBitmap.width.toFloat(),
                    rectBitmap.height.toFloat(),
                    Path.Direction.CW,
                )
            }
            canvas.drawPath(path, paint)
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            canvas.drawBitmap(rectBitmap, 0f, 0f, paint)
            rectBitmap.recycle()
            out
        } catch (_: Exception) {
            rectBitmap
        }
    }

    fun encodeCurrentAsBase64Jpeg(
        region: NormalizedRegion? = null,
        isCircle: Boolean = false,
        quality: Int = 82,
    ): String? {
        val base = currentBitmap ?: return null
        if (base.isRecycled) return null

        val target = if (region != null) {
            createSelectionCrop(region, isCircle) ?: base
        } else {
            base
        }

        return try {
            ByteArrayOutputStream().use { out ->
                if (!target.compress(Bitmap.CompressFormat.JPEG, quality, out)) {
                    return null
                }
                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            }
        } finally {
            if (target !== base && !target.isRecycled) {
                try {
                    target.recycle()
                } catch (_: Exception) {
                }
            }
        }
    }

    /**
     * Releases the raw screenshot bitmap immediately when clearing context.
     */
    fun clearBitmapKeepIdleState() {
        clearBitmapOnly()
        if (_state.value is ScreenCaptureState.PreviewReady) {
            _state.value = ScreenCaptureState.Idle
        }
    }

    private fun clearBitmapOnly() {
        val old = currentBitmap
        currentBitmap = null
        if (old != null && !old.isRecycled) {
            try {
                old.recycle()
            } catch (_: Exception) {
            }
        }
    }
}
