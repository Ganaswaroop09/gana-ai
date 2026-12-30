package com.ganaai.app.actions

import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Locale

data class LaunchableApp(
    val label: String,
    val packageName: String,
    val normalizedLabel: String,
)

sealed interface AppMatchResult {
    data class Exact(val app: LaunchableApp) : AppMatchResult
    data class Ambiguous(val candidates: List<LaunchableApp>) : AppMatchResult
    data object NotFound : AppMatchResult
}

/**
 * Dynamically detects installed launchable apps via PackageManager
 * (respecting Android 11+ <queries> visibility without QUERY_ALL_PACKAGES).
 */
class InstalledAppsMatcher(private val context: Context) {

    fun loadLaunchableApps(): List<LaunchableApp> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, android.content.pm.PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
            }
        } catch (_: Exception) {
            return emptyList()
        }

        val seenPackages = mutableSetOf<String>()
        val result = mutableListOf<LaunchableApp>()
        for (ri in resolved) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg == context.packageName || !seenPackages.add(pkg)) continue
            val label = try {
                ri.loadLabel(pm)?.toString()?.trim().orEmpty()
            } catch (_: Exception) {
                ""
            }
            if (label.isBlank()) continue
            result.add(
                LaunchableApp(
                    label = label,
                    packageName = pkg,
                    normalizedLabel = normalize(label),
                ),
            )
        }
        return result.sortedBy { it.label.lowercase(Locale.ROOT) }
    }

    fun match(query: String, apps: List<LaunchableApp> = loadLaunchableApps()): AppMatchResult {
        val cleanQuery = normalize(query)
        if (cleanQuery.isBlank() || apps.isEmpty()) return AppMatchResult.NotFound

        // 1. Exact normalized label match
        val exactMatches = apps.filter { it.normalizedLabel == cleanQuery }
        if (exactMatches.size == 1) return AppMatchResult.Exact(exactMatches.first())
        if (exactMatches.size > 1) return AppMatchResult.Ambiguous(exactMatches.take(4))

        // 2. Scored matching: prefix, whole-word, substring, token overlap
        val queryTokens = cleanQuery.split(' ').filter { it.isNotBlank() }
        val scored = apps.mapNotNull { app ->
            val score = scoreMatch(cleanQuery, queryTokens, app.normalizedLabel)
            if (score >= MIN_MATCH_SCORE) app to score else null
        }.sortedWith(
            compareByDescending<Pair<LaunchableApp, Int>> { it.second }
                .thenBy { it.first.label.length },
        )

        if (scored.isEmpty()) return AppMatchResult.NotFound

        val topScore = scored.first().second
        val closeMatches = scored
            .filter { topScore - it.second <= 12 }
            .map { it.first }

        return if (closeMatches.size == 1) {
            AppMatchResult.Exact(closeMatches.first())
        } else if (topScore >= 95 && scored.getOrNull(1)?.second?.let { topScore - it >= 10 } == true) {
            AppMatchResult.Exact(scored.first().first)
        } else {
            AppMatchResult.Ambiguous(closeMatches.take(4))
        }
    }

    private fun scoreMatch(
        query: String,
        queryTokens: List<String>,
        label: String,
    ): Int {
        if (label == query) return 120
        val labelNoSpace = label.replace(" ", "")
        val queryNoSpace = query.replace(" ", "")
        if (labelNoSpace == queryNoSpace) return 115

        val labelTokens = label.split(' ').filter { it.isNotBlank() }
        if (label.startsWith(query)) return 100
        if (labelTokens.contains(query)) return 96
        if (label.contains(query)) return 86
        if (queryNoSpace.length >= 4 && labelNoSpace.contains(queryNoSpace)) return 84

        if (queryTokens.isNotEmpty()) {
            val matchedTokens = queryTokens.count { qt ->
                labelTokens.any { lt -> lt == qt || (qt.length >= 3 && lt.startsWith(qt)) }
            }
            if (matchedTokens == queryTokens.size) {
                return 88
            }
            if (matchedTokens > 0 && queryTokens.size >= 2) {
                return 60 + (matchedTokens * 15 / queryTokens.size)
            }
        }

        // Light edit-distance tolerance for slight speech-to-text typos (e.g., "watsapp" -> "whatsapp")
        if (queryNoSpace.length >= 5 && labelNoSpace.length >= 5) {
            val dist = levenshtein(queryNoSpace, labelNoSpace)
            val maxAllowed = if (queryNoSpace.length >= 7) 2 else 1
            if (dist <= maxAllowed) {
                return 78 - dist * 8
            }
        }
        return 0
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in a.indices) {
            curr[0] = i + 1
            for (j in b.indices) {
                val cost = if (a[i] == b[j]) 0 else 1
                curr[j + 1] = minOf(
                    curr[j] + 1,
                    prev[j + 1] + 1,
                    prev[j] + cost,
                )
            }
            System.arraycopy(curr, 0, prev, 0, curr.size)
        }
        return prev[b.length]
    }

    companion object {
        private const val MIN_MATCH_SCORE = 68

        fun normalize(raw: String): String = raw
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
