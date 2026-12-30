package com.ganaai.app.screen

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.ganaai.app.R
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Short-lived, one-shot foreground service for Stage 6 (Ask About Screen).
 *
 * Privacy guarantees:
 * - Starts ONLY after the user approves Android's official MediaProjection dialog.
 * - Captures EXACTLY ONE frame (no continuous recording or streaming).
 * - Immediately stops VirtualDisplay, ImageReader, and MediaProjection, then calls stopSelf().
 * - Rejects blank/black frames caused by FLAG_SECURE (banking, UPI, password, DRM apps).
 * - Stores the single frame only in [ScreenFrameBuffer] (in-memory, never saved to disk).
 */
class ScreenCaptureService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val captured = AtomicBoolean(false)

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            releaseResources()
            if (!captured.get()) {
                ScreenFrameBuffer.setError("Screen capture ended before a frame could be taken.")
            }
            stopSelf()
        }
    }

    private val timeoutRunnable = Runnable {
        if (captured.compareAndSet(false, true)) {
            releaseResources()
            ScreenFrameBuffer.setError(
                "Could not capture this screen in time. Some protected or DRM apps block screen capture.",
            )
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_CAPTURE) {
            captured.set(true)
            releaseResources()
            ScreenFrameBuffer.clear()
            stopSelf()
            return START_NOT_STICKY
        }

        ensureNotificationChannel()
        startForegroundMediaProjection(buildNotification())

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode != Activity.RESULT_OK || resultData == null) {
            ScreenFrameBuffer.setError("Screen capture permission was canceled.")
            stopSelf()
            return START_NOT_STICKY
        }

        if (mediaProjection != null && !captured.get()) {
            // A single-frame capture is already in flight; ignore duplicate start requests.
            return START_NOT_STICKY
        }

        captured.set(false)
        ScreenFrameBuffer.setCapturing()
        startSingleFrameCapture(resultCode, resultData)
        return START_NOT_STICKY
    }

    private fun startSingleFrameCapture(resultCode: Int, resultData: Intent) {
        try {
            val projectionManager =
                getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = projectionManager.getMediaProjection(resultCode, resultData)
            if (projection == null) {
                ScreenFrameBuffer.setError("Could not start screen capture session.")
                stopSelf()
                return
            }

            mediaProjection = projection
            projection.registerCallback(projectionCallback, handler)

            val (screenWidth, screenHeight, densityDpi) = getDisplaySpecs()
            val scale = minOf(1f, MAX_CAPTURE_DIM.toFloat() / max(screenWidth, screenHeight).toFloat())
            val targetWidth = (screenWidth * scale).roundToInt().coerceAtLeast(1)
            val targetHeight = (screenHeight * scale).roundToInt().coerceAtLeast(1)

            val reader = ImageReader.newInstance(
                targetWidth,
                targetHeight,
                PixelFormat.RGBA_8888,
                2,
            )
            imageReader = reader

            handler.postDelayed(timeoutRunnable, CAPTURE_TIMEOUT_MS)

            reader.setOnImageAvailableListener({ r ->
                if (captured.get()) return@setOnImageAvailableListener
                val image = try {
                    r.acquireLatestImage()
                } catch (_: Exception) {
                    null
                } ?: return@setOnImageAvailableListener

                if (!captured.compareAndSet(false, true)) {
                    image.close()
                    return@setOnImageAvailableListener
                }

                handler.removeCallbacks(timeoutRunnable)
                processSingleImage(image, targetWidth, targetHeight)
            }, handler)

            // Wait briefly so the system consent dialog finishes animating away before reading the frame.
            handler.postDelayed({
                if (captured.get() || mediaProjection == null) return@postDelayed
                try {
                    virtualDisplay = projection.createVirtualDisplay(
                        "GanaAI-OneShot",
                        targetWidth,
                        targetHeight,
                        densityDpi,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                        reader.surface,
                        null,
                        handler,
                    )
                } catch (_: Exception) {
                    if (captured.compareAndSet(false, true)) {
                        handler.removeCallbacks(timeoutRunnable)
                        releaseResources()
                        ScreenFrameBuffer.setError("Unable to start virtual display for screen capture.")
                        stopSelf()
                    }
                }
            }, DIALOG_SETTLE_DELAY_MS)
        } catch (_: SecurityException) {
            releaseResources()
            ScreenFrameBuffer.setError("Screen capture permission was denied by Android.")
            stopSelf()
        } catch (_: Exception) {
            releaseResources()
            ScreenFrameBuffer.setError("Screen capture failed to initialize. Please try again.")
            stopSelf()
        }
    }

    private fun processSingleImage(image: Image, width: Int, height: Int) {
        val bitmap = try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * width
            val paddedWidth = width + (rowPadding / pixelStride).coerceAtLeast(0)

            val temp = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
            temp.copyPixelsFromBuffer(buffer)
            if (paddedWidth != width) {
                val cropped = Bitmap.createBitmap(temp, 0, 0, width, height)
                temp.recycle()
                cropped
            } else {
                temp
            }
        } catch (_: Exception) {
            null
        } finally {
            try {
                image.close()
            } catch (_: Exception) {
            }
            // Stop capture IMMEDIATELY after acquiring the single frame.
            releaseResources()
        }

        if (bitmap == null) {
            ScreenFrameBuffer.setError("Could not read the captured frame. Please try again.")
        } else if (SensitiveScreenGuard.isLikelyBlankOrProtectedBitmap(bitmap)) {
            bitmap.recycle()
            ScreenFrameBuffer.setError(
                "This screen appears protected (FLAG_SECURE or blank) and cannot be captured or sent to AI. Banking, UPI, password, and DRM screens stay private.",
            )
        } else {
            val appCtx = runCatching {
                com.ganaai.app.overlay.ForegroundGameMonitor(this).resolveActiveAppContext()
            }.getOrNull()
            ScreenFrameBuffer.setPreview(
                bitmap = bitmap,
                sourceAppLabel = appCtx?.displayName,
                sourcePackage = appCtx?.packageName,
            )
        }
        stopSelf()
    }

    private fun getDisplaySpecs(): Triple<Int, Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            val dpi = resources.configuration.densityDpi
            Triple(bounds.width().coerceAtLeast(1), bounds.height().coerceAtLeast(1), dpi)
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            Triple(
                metrics.widthPixels.coerceAtLeast(1),
                metrics.heightPixels.coerceAtLeast(1),
                metrics.densityDpi,
            )
        }
    }

    private fun releaseResources() {
        handler.removeCallbacks(timeoutRunnable)
        try {
            virtualDisplay?.release()
        } catch (_: Exception) {
        }
        virtualDisplay = null

        try {
            imageReader?.setOnImageAvailableListener(null, null)
            imageReader?.close()
        } catch (_: Exception) {
        }
        imageReader = null

        val proj = mediaProjection
        mediaProjection = null
        if (proj != null) {
            try {
                proj.unregisterCallback(projectionCallback)
            } catch (_: Exception) {
            }
            try {
                proj.stop()
            } catch (_: Exception) {
            }
        }
    }

    override fun onDestroy() {
        releaseResources()
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Ask About Screen (One-Shot)",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Shown briefly while capturing one screenshot frame after your consent."
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_pipo_tile)
            .setContentTitle("Pipo is capturing one screen frame")
            .setContentText("Stops immediately after taking a single snapshot.")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    private fun startForegroundMediaProjection(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val ACTION_STOP_CAPTURE = "com.ganaai.app.action.STOP_SCREEN_CAPTURE"
        const val EXTRA_RESULT_CODE = "com.ganaai.app.extra.PROJECTION_RESULT_CODE"
        const val EXTRA_RESULT_DATA = "com.ganaai.app.extra.PROJECTION_RESULT_DATA"
        private const val CHANNEL_ID = "gana_ai_screen_capture"
        private const val NOTIFICATION_ID = 6001
        private const val MAX_CAPTURE_DIM = 1280
        private const val DIALOG_SETTLE_DELAY_MS = 380L
        private const val CAPTURE_TIMEOUT_MS = 4500L

        fun createIntent(context: Context, resultCode: Int, data: Intent): Intent =
            Intent(context, ScreenCaptureService::class.java).apply {
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }

        fun stopIntent(context: Context): Intent =
            Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_STOP_CAPTURE
            }

        /**
         * Returns the least disruptive supported Android MediaProjection consent intent.
         * On Android 14+ (API 34+), [MediaProjectionConfig.createConfigForDefaultDisplay]
         * skips the "Select an app to share or record" picker and asks directly for the
         * current display so the user can capture a single frame immediately.
         */
        fun createConsentIntent(context: Context): Intent {
            val projectionManager =
                context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                projectionManager.createScreenCaptureIntent(
                    MediaProjectionConfig.createConfigForDefaultDisplay(),
                )
            } else {
                projectionManager.createScreenCaptureIntent()
            }
        }
    }
}
