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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.ScreenshotMonitor
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import com.ganaai.app.ui.theme.BeakOrange
import com.ganaai.app.ui.theme.CreamBottom
import com.ganaai.app.ui.theme.DuckYellowSoft
import com.ganaai.app.ui.theme.HelmetBlue
import com.ganaai.app.ui.theme.HelmetBlueDark
import com.ganaai.app.ui.theme.HelmetBlueSoft
import com.ganaai.app.ui.theme.InkNavy
import com.ganaai.app.ui.theme.SkyMid
import com.ganaai.app.ui.theme.SkyTop
import com.ganaai.app.ui.theme.SoftDivider
import com.ganaai.app.ui.theme.SurfaceWhite

private data class FeatureItem(
    val title: String,
    val description: String,
    val examples: List<String>,
    val statusBadge: String,
    val isReady: Boolean,
    val icon: ImageVector,
    val iconBg: Color,
    val iconTint: Color,
)

/**
 * Honest overview of Gana AI features, showing clearly which capabilities are ready
 * now vs. scheduled for upcoming implementation stages.
 */
@Composable
fun FeaturesScreen(modifier: Modifier = Modifier) {
    val features = listOf(
        FeatureItem(
            title = "Animated Pipo Mascot",
            description = "Standing mascot with natural blinking, eye glances, head movement, breathing, and speaking lip-sync.",
            examples = listOf("Try Demo reply on the Home screen"),
            statusBadge = "Ready",
            isReady = true,
            icon = Icons.Rounded.AutoAwesome,
            iconBg = DuckYellowSoft,
            iconTint = InkNavy,
        ),
        FeatureItem(
            title = "Local History & Settings",
            description = "Private on-device Room database for chats and DataStore preferences for voice speed, pitch, and Pipo appearance.",
            examples = listOf("Persists automatically across restarts"),
            statusBadge = "Ready",
            isReady = true,
            icon = Icons.Rounded.Storage,
            iconBg = HelmetBlueSoft,
            iconTint = HelmetBlueDark,
        ),
        FeatureItem(
            title = "Quick Settings Tile",
            description = "Swipe down and tap Pipo to activate Gana AI or jump straight to Permissions if overlay access is missing.",
            examples = listOf("Long-press app shortcut is planned for a later stage"),
            statusBadge = "Ready",
            isReady = true,
            icon = Icons.Rounded.Widgets,
            iconBg = DuckYellowSoft,
            iconTint = InkNavy,
        ),
        FeatureItem(
            title = "Floating Pipo Overlay",
            description = "Draggable standing Pipo over other apps with edge snapping, expandable menu (Voice Assistant, Ask About Screen, Cancel), and clean service shutdown.",
            examples = listOf("Use Dismiss Pipo in menu, notification Dismiss, or tap tile again"),
            statusBadge = "Ready",
            isReady = true,
            icon = Icons.Rounded.Widgets,
            iconBg = Color(0xFFFFEFE3),
            iconTint = BeakOrange,
        ),
        FeatureItem(
            title = "Smart Voice Assistant",
            description = "Live speech text bubble, dynamic launch of any installed app, 5s follow-up prompt (\"Can I help you with anything else?\"), YES listens again, NO or 10s timeout enters static standby.",
            examples = listOf(
                "\"Open WhatsApp\"  ·  \"Open Instagram\"  ·  \"Open Gmail\"",
                "\"Open any installed app\"  ·  \"Time\"  ·  \"Today's date\"",
            ),
            statusBadge = "Ready",
            isReady = true,
            icon = Icons.Rounded.Mic,
            iconBg = HelmetBlueSoft,
            iconTint = HelmetBlue,
        ),
        FeatureItem(
            title = "Gemini AI Understanding",
            description = "Understands natural language, web & YouTube searches, compound commands, and answers general questions with saved conversation context.",
            examples = listOf("Add GEMINI_API_KEY in local.properties for cloud AI answers"),
            statusBadge = "Ready",
            isReady = true,
            icon = Icons.Rounded.PhoneAndroid,
            iconBg = DuckYellowSoft,
            iconTint = InkNavy,
        ),
        FeatureItem(
            title = "Ask About Screen",
            description = "Captures one single frame after your explicit consent, previews before upload, explains visible content, and respects FLAG_SECURE protected apps.",
            examples = listOf("Banking, UPI & DRM screens stay private", "Supports follow-up questions & voice output"),
            statusBadge = "Ready",
            isReady = true,
            icon = Icons.Rounded.ScreenshotMonitor,
            iconBg = Color(0xFFFFEFE3),
            iconTint = BeakOrange,
        ),
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(SkyTop, SkyMid, CreamBottom))),
    ) {
        GanaAmbientBackground()

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                Column(modifier = Modifier.padding(bottom = 4.dp)) {
                    Text(
                        text = "AI Features",
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Current stage status and planned capabilities",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            items(features) { item ->
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = SurfaceWhite.copy(alpha = 0.93f),
                    border = BorderStroke(1.dp, SoftDivider),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(item.iconBg),
                            ) {
                                Icon(
                                    imageVector = item.icon,
                                    contentDescription = null,
                                    tint = item.iconTint,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = item.statusBadge,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    color = if (item.isReady) Color(0xFF1D6F42) else HelmetBlueDark,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (item.isReady) Color(0xFFDDF5E6) else HelmetBlueSoft)
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = item.description,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (item.examples.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            item.examples.forEach { example ->
                                Text(
                                    text = "• $example",
                                    style = MaterialTheme.typography.labelMedium.copy(color = InkNavy),
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(8.dp)) }
        }
    }
}
