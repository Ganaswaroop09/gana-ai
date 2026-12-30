package com.ganaai.app.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Top-level destinations in the Gana AI management dashboard.
 */
enum class GanaDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
) {
    HOME(route = "home", label = "Home", icon = Icons.Rounded.Home),
    HISTORY(route = "history", label = "History", icon = Icons.Rounded.History),
    FEATURES(route = "features", label = "Features", icon = Icons.Rounded.AutoAwesome),
    SETTINGS(route = "settings", label = "Settings", icon = Icons.Rounded.Settings),
}
