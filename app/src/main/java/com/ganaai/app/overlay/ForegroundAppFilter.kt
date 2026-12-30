package com.ganaai.app.overlay

import java.util.Locale

/**
 * Snapshot of the resolved foreground application context.
 * Preserves [lastValidPackageName] when transient system windows (navigation bars,
 * System UI, keyboards, permission dialogs, or Gana AI's own overlay) appear.
 */
data class ActiveAppContext(
    val packageName: String?,
    val displayName: String?,
    val lastValidPackageName: String?,
    val lastValidDisplayName: String?,
    val windowClassName: String?,
    val lastValidTimestampMs: Long,
    val isHomeScreen: Boolean = false,
    val source: String = "none",
)

data class ForegroundEventSample(
    val packageName: String,
    val className: String? = null,
    val timestampMs: Long,
    val displayName: String? = null,
)

/**
 * Pure-JVM filtering and state-selection logic for foreground app detection.
 * Excludes Gana AI itself, Android System UI, System navigation, gesture overlays,
 * keyboards/IME, permission controllers, and other transient system windows.
 */
object ForegroundAppFilter {

    private val EXCLUDED_EXACT_PACKAGES = setOf(
        "android",
        "com.android.systemui",
        "com.android.internal.systemui",
        "com.android.navigation",
        "com.android.navigationbar",
        "com.oplus.systemui",
        "com.oplus.gesture",
        "com.oplus.safecenter",
        "com.coloros.gesture",
        "com.coloros.safecenter",
        "com.miui.systemui",
        "com.miui.gesture",
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.google.android.gms",
        "com.android.settings.intelligence",
    )

    private val EXCLUDED_PACKAGE_FRAGMENTS = listOf(
        ".systemui",
        ".navigation",
        "navigationbar",
        ".gesture",
        "inputmethod",
        "gboard",
        "honeyboard",
        "swiftkey",
        "latinime",
        ".ime",
        "swype",
        "fleksy",
        "permissioncontroller",
        "packageinstaller",
        "cellbroadcast",
        "screenshot",
        "screenrecorder",
        "pipo",
        "recents",
        "accessibility",
        "overlay",
    )

    private val EXCLUDED_DISPLAY_LABELS = setOf(
        "system navigation",
        "system ui",
        "systemui",
        "navigation bar",
        "android system",
        "gesture",
        "gestures",
        "permission controller",
        "package installer",
        "gboard",
        "samsung keyboard",
    )

    /**
     * Returns true for Gana AI itself, System UI, System navigation, gesture bars,
     * keyboards/IME, permission dialogs, and other transient system windows that must
     * never replace the user's active target app.
     */
    fun isTransientOrSystemPackage(
        packageName: String?,
        displayName: String? = null,
        selfPackageName: String,
    ): Boolean {
        val pkg = packageName?.trim().orEmpty()
        if (pkg.isBlank()) return true
        if (pkg.equals(selfPackageName, ignoreCase = true)) return true

        val lowerPkg = pkg.lowercase(Locale.ROOT)
        if (lowerPkg in EXCLUDED_EXACT_PACKAGES) return true
        if (EXCLUDED_PACKAGE_FRAGMENTS.any { lowerPkg.contains(it) }) return true

        val lowerLabel = displayName?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (lowerLabel.isNotBlank()) {
            if (lowerLabel in EXCLUDED_DISPLAY_LABELS) return true
            if (lowerLabel.contains("system navigation") ||
                lowerLabel.contains("navigation bar") ||
                lowerLabel.contains("system ui") ||
                lowerLabel.contains("keyboard") ||
                lowerLabel.contains("input method")
            ) {
                return true
            }
        }
        return false
    }

    /**
     * Resolves the current active app from chronological [events].
     * - Transient system windows (e.g. System navigation, IME, Gana AI) are ignored so
     *   the previous real app remains intact.
     * - Resuming a home launcher clears [ActiveAppContext.packageName] (user went Home).
     * - Resuming a valid app updates both current and lastValid context.
     * - If no valid transition appeared in [events], preserves [previousValid] only if
     *   it is still fresh within [maxCacheAgeMs].
     */
    fun resolveFromEvents(
        events: List<ForegroundEventSample>,
        selfPackageName: String,
        launcherPackages: Set<String>,
        previousValid: ActiveAppContext? = null,
        nowMs: Long,
        maxCacheAgeMs: Long = 10 * 60_000L,
    ): ActiveAppContext {
        var currentPkg: String? = null
        var currentLabel: String? = null
        var currentClass: String? = null
        var currentTs = 0L
        var wentHome = false

        var lastValidPkg = previousValid?.lastValidPackageName
        var lastValidLabel = previousValid?.lastValidDisplayName
        var lastValidTs = previousValid?.lastValidTimestampMs ?: 0L

        for (event in events.sortedBy { it.timestampMs }) {
            val pkg = event.packageName.trim()
            if (pkg.isBlank()) continue

            if (isTransientOrSystemPackage(pkg, event.displayName, selfPackageName)) {
                // Never overwrite the real active app with System navigation / UI / IME / self.
                continue
            }

            if (launcherPackages.any { it.equals(pkg, ignoreCase = true) }) {
                // User genuinely returned to the Home screen.
                currentPkg = null
                currentLabel = null
                currentClass = event.className
                currentTs = event.timestampMs
                wentHome = true
                continue
            }

            wentHome = false
            currentPkg = pkg
            currentLabel = event.displayName?.takeIf { it.isNotBlank() } ?: pkg
            currentClass = event.className
            currentTs = event.timestampMs

            lastValidPkg = currentPkg
            lastValidLabel = currentLabel
            lastValidTs = event.timestampMs
        }

        if (currentPkg != null) {
            return ActiveAppContext(
                packageName = currentPkg,
                displayName = currentLabel,
                lastValidPackageName = lastValidPkg,
                lastValidDisplayName = lastValidLabel,
                windowClassName = currentClass,
                lastValidTimestampMs = lastValidTs,
                isHomeScreen = false,
                source = "usage_events",
            )
        }

        if (wentHome) {
            return ActiveAppContext(
                packageName = null,
                displayName = null,
                lastValidPackageName = lastValidPkg,
                lastValidDisplayName = lastValidLabel,
                windowClassName = currentClass,
                lastValidTimestampMs = lastValidTs,
                isHomeScreen = true,
                source = "home_screen",
            )
        }

        val isFreshCache = !lastValidPkg.isNullOrBlank() &&
            lastValidTs > 0L &&
            (nowMs - lastValidTs) in 0L..maxCacheAgeMs

        return if (isFreshCache) {
            ActiveAppContext(
                packageName = lastValidPkg,
                displayName = lastValidLabel,
                lastValidPackageName = lastValidPkg,
                lastValidDisplayName = lastValidLabel,
                windowClassName = previousValid?.windowClassName,
                lastValidTimestampMs = lastValidTs,
                isHomeScreen = false,
                source = "last_valid_cached",
            )
        } else {
            ActiveAppContext(
                packageName = null,
                displayName = null,
                lastValidPackageName = lastValidPkg,
                lastValidDisplayName = lastValidLabel,
                windowClassName = null,
                lastValidTimestampMs = lastValidTs,
                isHomeScreen = false,
                source = "none",
            )
        }
    }
}
