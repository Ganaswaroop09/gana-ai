package com.ganaai.app.actions

import android.app.SearchManager
import android.content.Intent
import android.net.Uri
import java.net.URLEncoder
import java.util.Locale

data class InAppSearchPlan(
    val packageName: String,
    val appLabel: String,
    val uriString: String?,
    val useActionSearch: Boolean = false,
    val strategyName: String,
    val replyText: String,
)

/**
 * Extensible, pure-JVM in-app search strategy registry.
 * Maps a detected foreground app package/label to its supported in-app search deep link
 * or Android `ACTION_SEARCH` contract — never silently redirecting to Google Search.
 */
object InAppSearchRouter {

    fun buildPlan(
        packageName: String,
        appLabel: String,
        rawQuery: String,
    ): InAppSearchPlan? {
        val query = rawQuery.trim()
        if (packageName.isBlank() || query.isBlank()) return null

        val lowerPkg = packageName.lowercase(Locale.ROOT)
        val lowerLabel = appLabel.lowercase(Locale.ROOT)
        val encoded = URLEncoder.encode(query, "UTF-8").replace("+", "%20")

        return when {
            // YouTube (official app or compatible YouTube variant)
            lowerPkg == "com.google.android.youtube" ||
                (lowerLabel.contains("youtube") && !lowerPkg.contains("music") && !lowerLabel.contains("music")) ->
                InAppSearchPlan(
                    packageName = packageName,
                    appLabel = appLabel,
                    uriString = "https://www.youtube.com/results?search_query=$encoded",
                    strategyName = "youtube_deep_link",
                    replyText = "Searching YouTube for $query.",
                )

            // YouTube Music
            lowerPkg == "com.google.android.apps.youtube.music" ->
                InAppSearchPlan(
                    packageName = packageName,
                    appLabel = appLabel,
                    uriString = "https://music.youtube.com/search?q=$encoded",
                    strategyName = "youtube_music_deep_link",
                    replyText = "Searching YouTube Music for $query.",
                )

            // Google Play Store
            lowerPkg == "com.android.vending" ->
                InAppSearchPlan(
                    packageName = packageName,
                    appLabel = appLabel,
                    uriString = "market://search?q=$encoded",
                    strategyName = "play_store_market_uri",
                    replyText = "Searching Play Store for $query.",
                )

            // Spotify
            lowerPkg == "com.spotify.music" ->
                InAppSearchPlan(
                    packageName = packageName,
                    appLabel = appLabel,
                    uriString = "spotify:search:$encoded",
                    strategyName = "spotify_deep_link",
                    replyText = "Searching Spotify for $query.",
                )

            // Google Maps
            lowerPkg == "com.google.android.apps.maps" ->
                InAppSearchPlan(
                    packageName = packageName,
                    appLabel = appLabel,
                    uriString = "geo:0,0?q=$encoded",
                    strategyName = "maps_geo_uri",
                    replyText = "Searching Maps for $query.",
                )

            // Amazon Shopping
            lowerPkg == "in.amazon.mshop.android.shopping" || lowerPkg == "com.amazon.mshop.android.shopping" ->
                InAppSearchPlan(
                    packageName = packageName,
                    appLabel = appLabel,
                    uriString = "https://www.amazon.in/s?k=$encoded",
                    strategyName = "amazon_deep_link",
                    replyText = "Searching Amazon for $query.",
                )

            // Flipkart
            lowerPkg == "com.flipkart.android" ->
                InAppSearchPlan(
                    packageName = packageName,
                    appLabel = appLabel,
                    uriString = "https://www.flipkart.com/search?q=$encoded",
                    strategyName = "flipkart_deep_link",
                    replyText = "Searching Flipkart for $query.",
                )

            // Web browsers: run search directly inside the currently open browser
            lowerPkg.contains("chrome") || lowerPkg.contains("firefox") || lowerPkg.contains("brave") ||
                lowerPkg.contains("opera") || lowerPkg.contains("emmx") || lowerPkg.contains("duckduckgo") ||
                lowerPkg.contains("browser") ->
                InAppSearchPlan(
                    packageName = packageName,
                    appLabel = appLabel,
                    uriString = "https://www.google.com/search?q=$encoded",
                    strategyName = "browser_scoped_search",
                    replyText = "Searching in $appLabel for $query.",
                )

            // Any other installed app: caller may probe dynamic ACTION_SEARCH safely
            else -> null
        }
    }

    fun toIntent(plan: InAppSearchPlan, rawQuery: String): Intent {
        return if (plan.useActionSearch || plan.uriString == null) {
            Intent(Intent.ACTION_SEARCH).apply {
                putExtra(SearchManager.QUERY, rawQuery.trim())
                setPackage(plan.packageName)
            }
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse(plan.uriString)).setPackage(plan.packageName)
        }
    }

    fun supportedAppsSummary(): List<String> = listOf(
        "YouTube",
        "YouTube Music",
        "Google Chrome & other browsers",
        "Google Play Store",
        "Spotify",
        "Google Maps",
        "Amazon",
        "Flipkart",
        "Any installed app declaring Android ACTION_SEARCH",
    )
}
