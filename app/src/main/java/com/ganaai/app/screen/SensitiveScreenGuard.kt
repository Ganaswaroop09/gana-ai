package com.ganaai.app.screen

import android.graphics.Bitmap
import android.graphics.Color

/**
 * Privacy & security helpers for Stage 6 (Ask About Screen).
 *
 * Important honesty note:
 * - Android enforces FLAG_SECURE at the WindowManager/SurfaceFlinger level. We NEVER
 *   attempt to bypass FLAG_SECURE. Protected windows (banking, UPI, password managers,
 *   DRM video) render as blank/black frames under MediaProjection.
 * - Foreground package checks work only when the user voluntarily granted Usage Access
 *   and are a best-effort extra guard for well-known banking/UPI/DRM apps.
 */
object SensitiveScreenGuard {

    private val blockedPackageFragments = listOf(
        // UPI & payment wallets (India & global)
        "google.android.apps.nbu.paisa.user", // Google Pay
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp", // BHIM
        "com.mobikwik_new",
        "com.dreamplug.androidapp", // CRED
        "com.freecharge.android",
        "com.paypal.android",
        // Major Indian banks
        "com.sbi.",
        "com.snapwork.hdfc",
        "com.csam.icici.bank",
        "com.axis.mobile",
        "com.msf.kbank",
        "com.kotak.",
        "com.pnb.",
        "com.bankofbaroda.",
        "com.canarabank.",
        "com.unionbank.",
        "com.indusind.",
        // Password managers / authenticators
        "com.google.android.apps.authenticator2",
        "com.authy.authy",
        "com.bitwarden.",
        "com.onepassword.",
        "com.lastpass.",
        // DRM streaming apps
        "com.netflix.mediaclient",
        "com.amazon.avod.thirdpartyclient",
        "in.startv.hotstar",
        "com.disney.disneyplus",
    )

    fun isProtectedPackage(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        val lower = packageName.lowercase()
        return blockedPackageFragments.any { fragment -> lower.contains(fragment) }
    }

    /**
     * Checks a sparse grid of sampled pixels to detect whether the captured frame is
     * nearly pure black (the standard result when Android's FLAG_SECURE blocks capture).
     */
    fun isLikelyBlankOrProtected(
        sampleLuminances: List<Int>,
        darkThreshold: Int = 12,
        blankFractionThreshold: Double = 0.96,
    ): Boolean {
        if (sampleLuminances.isEmpty()) return true
        val darkCount = sampleLuminances.count { it <= darkThreshold }
        return darkCount.toDouble() / sampleLuminances.size.toDouble() >= blankFractionThreshold
    }

    fun isLikelyBlankOrProtectedBitmap(bitmap: Bitmap): Boolean {
        if (bitmap.width <= 0 || bitmap.height <= 0) return true
        val cols = 16
        val rows = 16
        val luminances = ArrayList<Int>(cols * rows)
        val stepX = (bitmap.width / cols).coerceAtLeast(1)
        val stepY = (bitmap.height / rows).coerceAtLeast(1)
        var y = stepY / 2
        while (y < bitmap.height) {
            var x = stepX / 2
            while (x < bitmap.width) {
                val pixel = bitmap.getPixel(x, y)
                val lum = (Color.red(pixel) * 299 + Color.green(pixel) * 587 + Color.blue(pixel) * 114) / 1000
                luminances.add(lum)
                x += stepX
            }
            y += stepY
        }
        return isLikelyBlankOrProtected(luminances)
    }
}
