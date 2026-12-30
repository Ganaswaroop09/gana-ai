package com.ganaai.app.overlay

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.util.Log

/**
 * Reliable optional foreground app & game monitor backed by Android UsageStatsManager.
 * - Filters out System UI, System navigation, gesture overlays, keyboards/IME, permission
 *   dialogs, and Gana AI's own package via [ForegroundAppFilter].
 * - Preserves the last valid foreground app when transient system windows appear.
 * - Clears current context cleanly when the user returns to the Home screen launcher.
 * - Uses an extended 2-minute event lookback with a 30-minute UsageStats fallback so
 *   watching a long video on YouTube does not lose context.
 */
class ForegroundGameMonitor(private val context: Context) {

    @Volatile
    private var cachedContext: ActiveAppContext? = null

    fun hasUsageAccess(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun isGameInForeground(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !hasUsageAccess()) {
            return false
        }
        val pkg = resolveActiveAppContext().packageName ?: return false
        if (pkg == context.packageName) return false
        return try {
            val info = context.packageManager.getApplicationInfo(pkg, 0)
            info.category == ApplicationInfo.CATEGORY_GAME
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Best-effort lookup of the current valid foreground package ONLY when Usage Access
     * has already been granted by the user. Returns null otherwise.
     */
    fun getForegroundPackageIfAllowed(): String? = resolveActiveAppContext().packageName

    /**
     * Resolves full [ActiveAppContext] with transient system window filtering,
     * launcher home-screen detection, and UsageStats fallback.
     */
    fun resolveActiveAppContext(): ActiveAppContext {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !hasUsageAccess()) {
            Log.d(TAG, "Usage Access not granted; cannot detect foreground app.")
            return ActiveAppContext(
                packageName = null,
                displayName = null,
                lastValidPackageName = cachedContext?.lastValidPackageName,
                lastValidDisplayName = cachedContext?.lastValidDisplayName,
                windowClassName = null,
                lastValidTimestampMs = cachedContext?.lastValidTimestampMs ?: 0L,
                source = "no_permission",
            )
        }

        val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return ActiveAppContext(
                packageName = null,
                displayName = null,
                lastValidPackageName = cachedContext?.lastValidPackageName,
                lastValidDisplayName = cachedContext?.lastValidDisplayName,
                windowClassName = null,
                lastValidTimestampMs = cachedContext?.lastValidTimestampMs ?: 0L,
                source = "unavailable",
            )

        val now = System.currentTimeMillis()
        val launcherPackages = queryLauncherPackages()
        val eventSamples = queryRecentActivityEvents(manager, startMs = now - EVENT_LOOKBACK_MS, endMs = now)

        var resolved = ForegroundAppFilter.resolveFromEvents(
            events = eventSamples,
            selfPackageName = context.packageName,
            launcherPackages = launcherPackages,
            previousValid = cachedContext,
            nowMs = now,
            maxCacheAgeMs = MAX_CACHE_AGE_MS,
        )

        // If user has been inside one app (e.g. watching YouTube > 2 min) with no recent events
        // and no fresh cache, fall back to queryUsageStats for the most recently used valid app.
        if (resolved.packageName == null && !resolved.isHomeScreen && resolved.source == "none") {
            val statsFallback = queryMostRecentValidUsageApp(manager, launcherPackages, now)
            if (statsFallback != null) {
                resolved = statsFallback
            }
        }

        cachedContext = resolved
        Log.d(
            TAG,
            "ActiveApp resolved: pkg=${resolved.packageName}, label=${resolved.displayName}, " +
                "lastValid=${resolved.lastValidPackageName}, home=${resolved.isHomeScreen}, " +
                "source=${resolved.source}",
        )
        return resolved
    }

    private fun queryRecentActivityEvents(
        manager: UsageStatsManager,
        startMs: Long,
        endMs: Long,
    ): List<ForegroundEventSample> {
        val events = try {
            manager.queryEvents(startMs, endMs)
        } catch (e: Exception) {
            Log.w(TAG, "queryEvents failed: ${e.javaClass.simpleName}")
            return emptyList()
        }

        val samples = mutableListOf<ForegroundEventSample>()
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val isResumed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
            } else {
                @Suppress("DEPRECATION")
                event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
            }
            if (isResumed && !event.packageName.isNullOrBlank()) {
                val pkg = event.packageName
                val label = resolveAppLabel(pkg)
                samples.add(
                    ForegroundEventSample(
                        packageName = pkg,
                        className = event.className,
                        timestampMs = event.timeStamp,
                        displayName = label,
                    ),
                )
            }
        }
        return samples
    }

    private fun queryMostRecentValidUsageApp(
        manager: UsageStatsManager,
        launcherPackages: Set<String>,
        nowMs: Long,
    ): ActiveAppContext? {
        val stats = try {
            manager.queryUsageStats(
                UsageStatsManager.INTERVAL_DAILY,
                nowMs - USAGE_STATS_FALLBACK_MS,
                nowMs,
            )
        } catch (_: Exception) {
            return null
        } ?: return null

        val best = stats
            .filter { it.lastTimeUsed >= nowMs - USAGE_STATS_FALLBACK_MS && !it.packageName.isNullOrBlank() }
            .sortedByDescending { it.lastTimeUsed }
            .firstOrNull { entry ->
                val pkg = entry.packageName
                val label = resolveAppLabel(pkg)
                !ForegroundAppFilter.isTransientOrSystemPackage(pkg, label, context.packageName) &&
                    launcherPackages.none { it.equals(pkg, ignoreCase = true) }
            } ?: return null

        val label = resolveAppLabel(best.packageName)
        return ActiveAppContext(
            packageName = best.packageName,
            displayName = label,
            lastValidPackageName = best.packageName,
            lastValidDisplayName = label,
            windowClassName = null,
            lastValidTimestampMs = best.lastTimeUsed,
            isHomeScreen = false,
            source = "usage_stats",
        )
    }

    private fun queryLauncherPackages(): Set<String> {
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return try {
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.queryIntentActivities(
                    homeIntent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            }
            resolved.mapNotNull { it.activityInfo?.packageName }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    private fun resolveAppLabel(packageName: String): String {
        return try {
            val info = context.packageManager.getApplicationInfo(packageName, 0)
            context.packageManager.getApplicationLabel(info).toString().ifBlank { packageName }
        } catch (_: Exception) {
            packageName
        }
    }

    companion object {
        private const val TAG = "GanaAppContext"
        private const val EVENT_LOOKBACK_MS = 2 * 60_000L
        private const val USAGE_STATS_FALLBACK_MS = 30 * 60_000L
        private const val MAX_CACHE_AGE_MS = 10 * 60_000L
    }
}
