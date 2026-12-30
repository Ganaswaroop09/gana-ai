package com.ganaai.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.ScreenshotMonitor
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ganaai.app.BuildConfig
import com.ganaai.app.data.prefs.GanaPreferences
import com.ganaai.app.integrations.SpotifyConnectionState
import com.ganaai.app.ui.theme.BeakOrange
import com.ganaai.app.ui.theme.CreamBottom
import com.ganaai.app.ui.theme.DuckYellowSoft
import com.ganaai.app.ui.theme.HelmetBlue
import com.ganaai.app.ui.theme.HelmetBlueDark
import com.ganaai.app.ui.theme.HelmetBlueSoft
import com.ganaai.app.ui.theme.InkNavy
import com.ganaai.app.ui.theme.SkyMid
import com.ganaai.app.ui.theme.SkyTop
import com.ganaai.app.ui.theme.SlateMuted
import com.ganaai.app.ui.theme.SoftDivider
import com.ganaai.app.ui.theme.SurfaceWhite
import java.util.Locale

import com.ganaai.app.updater.UpdateInfo
import com.ganaai.app.updater.UpdateUiState

/**
 * Full Settings dashboard persisted via DataStore Preferences.
 * Includes manual Check for Updates (no background polling) with SHA-256 and
 * signing-certificate verification before handing off to Android's installer.
 * Per project plan, no Gemini API key field is included in Settings.
 */
@Composable
fun SettingsScreen(
    preferences: GanaPreferences,
    updateUiState: UpdateUiState,
    accountLabel: String,
    onOpenAccount: () -> Unit,
    spotifyState: SpotifyConnectionState,
    onConnectSpotify: () -> Unit,
    onDisconnectSpotify: () -> Unit,
    onSetVoiceMuted: (Boolean) -> Unit,
    onSetAutoPlayVoice: (Boolean) -> Unit,
    onSetSpeechRate: (Float) -> Unit,
    onSetVoicePitch: (Float) -> Unit,
    onSetIdleAnimation: (Boolean) -> Unit,
    onSetFloatingSize: (Float) -> Unit,
    onSetSnapToEdge: (Boolean) -> Unit,
    onSetScreenUseText: (Boolean) -> Unit,
    onSetScreenUseScreenshot: (Boolean) -> Unit,
    onClearScreenContext: () -> Unit,
    onStopScreenCapture: () -> Unit,
    onOpenPermissions: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onDownloadUpdate: (UpdateInfo) -> Unit,
    onCancelDownload: () -> Unit,
    onInstallUpdate: (UpdateInfo) -> Unit,
    onOpenInstallPermission: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(SkyTop, SkyMid, CreamBottom))),
    ) {
        GanaAmbientBackground()

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                Column {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Text(
                        text = "Voice, Pipo appearance, and privacy",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            // Account & Cloud Sync card
            item {
                SettingsSectionCard(title = "Account & Cloud Sync") {
                    Text(
                        text = accountLabel,
                        style = MaterialTheme.typography.bodyMedium.copy(color = InkNavy),
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = onOpenAccount,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = HelmetBlue,
                            contentColor = SurfaceWhite,
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Manage Account",
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            // Spotify Music (App Remote SDK) card
            item {
                SettingsSectionCard(title = "Spotify Music") {
                    val statusText = when (spotifyState) {
                        SpotifyConnectionState.NotConfigured ->
                            "Spotify Client ID isn't configured yet. Add SPOTIFY_CLIENT_ID to local.properties."
                        SpotifyConnectionState.SpotifyNotInstalled ->
                            "Spotify isn't installed on this phone."
                        SpotifyConnectionState.Disconnected ->
                            "Not connected. Authorize Spotify to play, pause, resume, and skip tracks."
                        SpotifyConnectionState.Connecting ->
                            "Connecting to Spotify…"
                        is SpotifyConnectionState.Connected -> {
                            val track = spotifyState.trackName
                            if (!track.isNullOrBlank()) {
                                val artist = spotifyState.artistName?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                                val playback = if (spotifyState.isPaused) "Paused" else "Playing"
                                "$playback: $track$artist"
                            } else {
                                "Connected to Spotify."
                            }
                        }
                        is SpotifyConnectionState.Error -> spotifyState.message
                    }
                    val spotifyGreen = Color(0xFF1DB954)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFFE8F7EE)),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = spotifyGreen,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = if (spotifyState is SpotifyConnectionState.Error) BeakOrange else InkNavy,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    if (spotifyState is SpotifyConnectionState.Connected) {
                        OutlinedButton(
                            onClick = onDisconnectSpotify,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, SoftDivider),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "Disconnect Spotify",
                                color = InkNavy,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    } else {
                        val canConnect = spotifyState !is SpotifyConnectionState.Connecting &&
                            spotifyState !is SpotifyConnectionState.SpotifyNotInstalled &&
                            spotifyState !is SpotifyConnectionState.NotConfigured
                        Button(
                            onClick = onConnectSpotify,
                            enabled = canConnect,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = spotifyGreen,
                                contentColor = SurfaceWhite,
                            ),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = if (spotifyState is SpotifyConnectionState.Connecting) {
                                    "Connecting…"
                                } else {
                                    "Connect Spotify"
                                },
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            // Screen Context section
            item {
                SettingsSectionCard(title = "Screen Context") {
                    ToggleRow(
                        icon = Icons.Rounded.TextFields,
                        iconBg = HelmetBlueSoft,
                        iconTint = HelmetBlueDark,
                        title = "Use text from screen",
                        subtitle = "Ask Pipo to read and explain visible text in selections",
                        checked = preferences.screenUseText,
                        onCheckedChange = onSetScreenUseText,
                    )

                    HorizontalDivider(color = SoftDivider, modifier = Modifier.padding(vertical = 8.dp))

                    ToggleRow(
                        icon = Icons.Rounded.ScreenshotMonitor,
                        iconBg = DuckYellowSoft,
                        iconTint = InkNavy,
                        title = "Use screenshot",
                        subtitle = "Attach only your cropped selection after confirmation",
                        checked = preferences.screenUseScreenshot,
                        onCheckedChange = onSetScreenUseScreenshot,
                    )

                    HorizontalDivider(color = SoftDivider, modifier = Modifier.padding(vertical = 8.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        OutlinedButton(
                            onClick = onClearScreenContext,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, SoftDivider),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = InkNavy,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Clear screen context",
                                color = InkNavy,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            )
                        }

                        OutlinedButton(
                            onClick = onStopScreenCapture,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, BeakOrange.copy(alpha = 0.5f)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.StopCircle,
                                contentDescription = null,
                                tint = BeakOrange,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Stop screen capture",
                                color = BeakOrange,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Android requires a one-time confirmation to capture a single frame (system-level Circle to Search is unavailable to regular apps). Capture stops immediately after one frame and protected apps stay private.",
                        style = MaterialTheme.typography.bodySmall.copy(color = SlateMuted),
                    )
                }
            }

            // Voice settings section
            item {
                SettingsSectionCard(title = "Voice Settings") {
                    ToggleRow(
                        icon = if (preferences.voiceMuted) {
                            Icons.AutoMirrored.Rounded.VolumeOff
                        } else {
                            Icons.AutoMirrored.Rounded.VolumeUp
                        },
                        iconBg = Color(0xFFFFEFE3),
                        iconTint = BeakOrange,
                        title = "Mute spoken replies",
                        subtitle = "Keep text & mouth animations without audio",
                        checked = preferences.voiceMuted,
                        onCheckedChange = onSetVoiceMuted,
                    )

                    HorizontalDivider(color = SoftDivider, modifier = Modifier.padding(vertical = 8.dp))

                    ToggleRow(
                        icon = Icons.AutoMirrored.Rounded.VolumeUp,
                        iconBg = HelmetBlueSoft,
                        iconTint = HelmetBlueDark,
                        title = "Auto-play voice replies",
                        subtitle = "Indian English male voice (en-in-assistant-10 · Gemini 3.8 TTS)",
                        checked = preferences.autoPlayVoice,
                        onCheckedChange = onSetAutoPlayVoice,
                    )

                    HorizontalDivider(color = SoftDivider, modifier = Modifier.padding(vertical = 8.dp))

                    SliderRow(
                        icon = Icons.Rounded.Speed,
                        iconBg = HelmetBlueSoft,
                        iconTint = HelmetBlueDark,
                        title = "Speech speed",
                        valueLabel = String.format(Locale.US, "%.2fx", preferences.voiceSpeechRate),
                        value = preferences.voiceSpeechRate,
                        valueRange = 0.6f..1.6f,
                        onValueChange = onSetSpeechRate,
                    )

                    HorizontalDivider(color = SoftDivider, modifier = Modifier.padding(vertical = 8.dp))

                    SliderRow(
                        icon = Icons.Rounded.Tune,
                        iconBg = DuckYellowSoft,
                        iconTint = InkNavy,
                        title = "Voice pitch",
                        valueLabel = String.format(Locale.US, "%.2fx", preferences.voicePitch),
                        value = preferences.voicePitch,
                        valueRange = 0.8f..1.5f,
                        onValueChange = onSetVoicePitch,
                    )
                }
            }

            // Pipo appearance section
            item {
                SettingsSectionCard(title = "Pipo Appearance") {
                    ToggleRow(
                        icon = Icons.Rounded.AutoAwesome,
                        iconBg = HelmetBlueSoft,
                        iconTint = HelmetBlue,
                        title = "Idle animation",
                        subtitle = "Natural blinking, glances & subtle breathing",
                        checked = preferences.pipoIdleAnimationEnabled,
                        onCheckedChange = onSetIdleAnimation,
                    )

                    HorizontalDivider(color = SoftDivider, modifier = Modifier.padding(vertical = 8.dp))

                    SliderRow(
                        icon = Icons.Rounded.OpenInFull,
                        iconBg = DuckYellowSoft,
                        iconTint = InkNavy,
                        title = "Floating Pipo size",
                        valueLabel = "${preferences.pipoFloatingSizeDp.toInt()} dp",
                        value = preferences.pipoFloatingSizeDp,
                        valueRange = 72f..128f,
                        onValueChange = onSetFloatingSize,
                    )

                    HorizontalDivider(color = SoftDivider, modifier = Modifier.padding(vertical = 8.dp))

                    ToggleRow(
                        icon = Icons.Rounded.Lock,
                        iconBg = Color(0xFFFFEFE3),
                        iconTint = BeakOrange,
                        title = "Snap to screen edge",
                        subtitle = "Gently docks Pipo to the nearest side when released",
                        checked = preferences.pipoSnapToEdge,
                        onCheckedChange = onSetSnapToEdge,
                    )
                }
            }

            // Permissions & Privacy (opens full Stage 2 PermissionsScreen)
            item {
                SettingsSectionCard(title = "Permissions & Privacy") {
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(DuckYellowSoft)
                            .padding(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            tint = HelmetBlueDark,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "No permanent overlay, no background microphone listening, and no idle AI requests.",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = InkNavy,
                                fontWeight = FontWeight.Medium,
                            ),
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    androidx.compose.material3.Button(
                        onClick = onOpenPermissions,
                        shape = RoundedCornerShape(999.dp),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = HelmetBlue,
                            contentColor = SurfaceWhite,
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Manage permissions",
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            // Updates & About card (manual check only; zero background polling)
            item {
                UpdatesAndAboutCard(
                    updateUiState = updateUiState,
                    onCheckForUpdates = onCheckForUpdates,
                    onDownloadUpdate = onDownloadUpdate,
                    onCancelDownload = onCancelDownload,
                    onInstallUpdate = onInstallUpdate,
                    onOpenInstallPermission = onOpenInstallPermission,
                )
            }

            item { Spacer(modifier = Modifier.height(8.dp)) }
        }
    }
}

@Composable
private fun UpdatesAndAboutCard(
    updateUiState: UpdateUiState,
    onCheckForUpdates: () -> Unit,
    onDownloadUpdate: (UpdateInfo) -> Unit,
    onCancelDownload: () -> Unit,
    onInstallUpdate: (UpdateInfo) -> Unit,
    onOpenInstallPermission: () -> Unit,
) {
    SettingsSectionCard(title = "Updates & About") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(HelmetBlueSoft),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = null,
                    tint = HelmetBlueDark,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Gana AI · Version ${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "Build ${BuildConfig.VERSION_CODE} · Stage 4.1 · Target SDK 35",
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        when (updateUiState) {
            UpdateUiState.Idle -> {
                androidx.compose.material3.OutlinedButton(
                    onClick = onCheckForUpdates,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, HelmetBlue.copy(alpha = 0.4f)),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Check for Updates",
                        color = HelmetBlueDark,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            UpdateUiState.Checking -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(HelmetBlueSoft.copy(alpha = 0.65f))
                        .padding(vertical = 10.dp),
                ) {
                    androidx.compose.material3.CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = HelmetBlue,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Checking for updates…",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = HelmetBlueDark,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
            }

            UpdateUiState.UpToDate -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "You're up to date with the latest version.",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = Color(0xFF1D6F42),
                            fontWeight = FontWeight.SemiBold,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFFDDF5E6))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                    androidx.compose.material3.OutlinedButton(
                        onClick = onCheckForUpdates,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, SoftDivider),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Check again",
                            color = InkNavy,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            is UpdateUiState.Available -> {
                val info = updateUiState.info
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(DuckYellowSoft)
                        .padding(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Update available: v${info.versionName}",
                            style = MaterialTheme.typography.titleMedium.copy(
                                color = InkNavy,
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                        if (info.sizeBytes > 0L) {
                            Text(
                                text = formatMegabytes(info.sizeBytes),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    color = HelmetBlueDark,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                        }
                    }
                    if (info.releaseNotes.isNotBlank()) {
                        Text(
                            text = info.releaseNotes,
                            style = MaterialTheme.typography.bodyMedium.copy(color = InkNavy),
                        )
                    }
                    androidx.compose.material3.Button(
                        onClick = { onDownloadUpdate(info) },
                        shape = RoundedCornerShape(999.dp),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = HelmetBlue,
                            contentColor = SurfaceWhite,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Download Update", fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            is UpdateUiState.Downloading -> {
                val pct = (updateUiState.progress * 100f).toInt().coerceIn(0, 100)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Downloading v${updateUiState.info.versionName}…",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = HelmetBlueDark,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                        Text(
                            text = "$pct%",
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = HelmetBlueDark,
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                    }
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { updateUiState.progress },
                        color = HelmetBlue,
                        trackColor = HelmetBlueSoft,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp)),
                    )
                    androidx.compose.material3.OutlinedButton(
                        onClick = onCancelDownload,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, SoftDivider),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Cancel", color = InkNavy, fontWeight = FontWeight.Medium)
                    }
                }
            }

            is UpdateUiState.ReadyToInstall -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "v${updateUiState.info.versionName} passed SHA-256 & signature checks.",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = Color(0xFF1D6F42),
                            fontWeight = FontWeight.SemiBold,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFFDDF5E6))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                    androidx.compose.material3.Button(
                        onClick = { onInstallUpdate(updateUiState.info) },
                        shape = RoundedCornerShape(999.dp),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = HelmetBlue,
                            contentColor = SurfaceWhite,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Install Update", fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            is UpdateUiState.NeedsInstallPermission -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Verified v${updateUiState.info.versionName} is ready. Allow \"Install unknown apps\" for Gana AI, then return and tap Install.",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = InkNavy,
                            fontWeight = FontWeight.Medium,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(DuckYellowSoft)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                    androidx.compose.material3.Button(
                        onClick = onOpenInstallPermission,
                        shape = RoundedCornerShape(999.dp),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = HelmetBlue,
                            contentColor = SurfaceWhite,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Allow in Settings", fontWeight = FontWeight.SemiBold)
                    }
                    androidx.compose.material3.OutlinedButton(
                        onClick = { onInstallUpdate(updateUiState.info) },
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, HelmetBlue.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Install Update", color = HelmetBlueDark, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            is UpdateUiState.Error -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = updateUiState.message,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = Color(0xFFB33822),
                            fontWeight = FontWeight.Medium,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFFFFEAE6))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                    androidx.compose.material3.OutlinedButton(
                        onClick = onCheckForUpdates,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, HelmetBlue.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Try again", color = HelmetBlueDark, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

private fun formatMegabytes(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = SurfaceWhite.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, SoftDivider),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium.copy(
                    color = HelmetBlueDark,
                    fontWeight = FontWeight.Bold,
                ),
                modifier = Modifier.padding(bottom = 10.dp),
            )
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    icon: ImageVector,
    iconBg: Color,
    iconTint: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(iconBg),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(text = subtitle, style = MaterialTheme.typography.labelMedium)
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = SurfaceWhite,
                checkedTrackColor = HelmetBlue,
            ),
        )
    }
}

@Composable
private fun SliderRow(
    icon: ImageVector,
    iconBg: Color,
    iconTint: Color,
    title: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(iconBg),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelMedium.copy(
                    color = HelmetBlueDark,
                    fontWeight = FontWeight.Bold,
                ),
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = HelmetBlue,
                activeTrackColor = HelmetBlue,
                inactiveTrackColor = SlateMuted.copy(alpha = 0.2f),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
        )
    }
}
