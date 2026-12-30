package com.ganaai.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val GanaLightColorScheme = lightColorScheme(
    primary = HelmetBlue,
    onPrimary = SurfaceWhite,
    primaryContainer = HelmetBlueSoft,
    onPrimaryContainer = HelmetBlueDark,
    secondary = BeakOrange,
    onSecondary = SurfaceWhite,
    secondaryContainer = DuckYellowSoft,
    onSecondaryContainer = InkNavy,
    tertiary = CheekBlush,
    background = SkyMid,
    onBackground = InkNavy,
    surface = SurfaceWhite,
    onSurface = InkNavy,
    surfaceVariant = ColorTokens.SurfaceSoft,
    onSurfaceVariant = SlateMuted,
    outlineVariant = SoftDivider,
)

private object ColorTokens {
    val SurfaceSoft = androidx.compose.ui.graphics.Color(0xFFF1F7FC)
}

@Composable
fun GanaAITheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = GanaLightColorScheme,
        typography = GanaTypography,
        content = content,
    )
}
