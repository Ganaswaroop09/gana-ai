package com.ganaai.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ganaai.app.ui.theme.BeakOrange
import com.ganaai.app.ui.theme.HelmetBlue
import com.ganaai.app.ui.theme.HelmetBlueDark
import com.ganaai.app.ui.theme.HelmetBlueSoft
import com.ganaai.app.ui.theme.SlateMuted
import com.ganaai.app.voice.VoicePlaybackState
import com.ganaai.app.voice.VoicePlaybackStatus

/**
 * Compact speaker icon placed beside every AI response bubble.
 */
@Composable
fun MessageSpeakerButton(
    messageId: Long,
    playbackState: VoicePlaybackState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isActive = playbackState.activeMessageId == messageId
    val status = if (isActive) playbackState.status else VoicePlaybackStatus.IDLE

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(
                when (status) {
                    VoicePlaybackStatus.PLAYING -> Color(0xFFFFEFE3)
                    VoicePlaybackStatus.PAUSED -> HelmetBlueSoft
                    VoicePlaybackStatus.ERROR -> Color(0xFFFFEAE6)
                    else -> HelmetBlueSoft.copy(alpha = 0.72f)
                },
            )
            .clickable(onClick = onClick),
    ) {
        when (status) {
            VoicePlaybackStatus.LOADING -> CircularProgressIndicator(
                strokeWidth = 2.dp,
                color = HelmetBlue,
                modifier = Modifier.size(14.dp),
            )
            VoicePlaybackStatus.PLAYING -> Icon(
                imageVector = Icons.Rounded.Pause,
                contentDescription = "Pause voice",
                tint = BeakOrange,
                modifier = Modifier.size(16.dp),
            )
            VoicePlaybackStatus.PAUSED -> Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = "Resume voice",
                tint = HelmetBlueDark,
                modifier = Modifier.size(16.dp),
            )
            else -> Icon(
                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = "Play voice",
                tint = if (status == VoicePlaybackStatus.ERROR) Color(0xFFB33822) else HelmetBlueDark,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * Inline Replay / Pause-Resume / Stop control bar displayed beneath an active AI message bubble.
 */
@Composable
fun MessagePlaybackBar(
    messageId: Long,
    playbackState: VoicePlaybackState,
    onPauseOrResume: () -> Unit,
    onReplay: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (playbackState.activeMessageId != messageId) return

    when (playbackState.status) {
        VoicePlaybackStatus.IDLE -> Unit
        VoicePlaybackStatus.ERROR -> {
            if (!playbackState.errorMessage.isNullOrBlank()) {
                Text(
                    text = playbackState.errorMessage,
                    style = MaterialTheme.typography.labelSmall.copy(color = Color(0xFFB33822)),
                    modifier = modifier.padding(top = 4.dp),
                )
            }
        }
        VoicePlaybackStatus.LOADING -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = modifier.padding(top = 4.dp),
            ) {
                CircularProgressIndicator(
                    strokeWidth = 1.5.dp,
                    color = HelmetBlue,
                    modifier = Modifier.size(12.dp),
                )
                Text(
                    text = "Generating voice…",
                    style = MaterialTheme.typography.labelSmall.copy(color = SlateMuted),
                )
                Spacer(modifier = Modifier.width(2.dp))
                MiniControlChip(
                    icon = Icons.Rounded.Stop,
                    label = "Cancel",
                    onClick = onStop,
                )
            }
        }
        VoicePlaybackStatus.PLAYING, VoicePlaybackStatus.PAUSED -> {
            val isPlaying = playbackState.status == VoicePlaybackStatus.PLAYING
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = modifier.padding(top = 6.dp),
            ) {
                MiniControlChip(
                    icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    label = if (isPlaying) "Pause" else "Resume",
                    onClick = onPauseOrResume,
                )
                MiniControlChip(
                    icon = Icons.Rounded.Replay,
                    label = "Replay",
                    onClick = onReplay,
                )
                MiniControlChip(
                    icon = Icons.Rounded.Stop,
                    label = "Stop",
                    onClick = onStop,
                )
            }
        }
    }
}

@Composable
private fun MiniControlChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(HelmetBlueSoft.copy(alpha = 0.85f))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = HelmetBlueDark,
            modifier = Modifier.size(13.dp),
        )
        Spacer(modifier = Modifier.width(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                color = HelmetBlueDark,
                fontWeight = FontWeight.SemiBold,
            ),
        )
    }
}
