package com.ganaai.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ganaai.app.ui.components.MessagePlaybackBar
import com.ganaai.app.ui.components.MessageSpeakerButton
import com.ganaai.app.voice.GeminiVoicePlayer
import com.ganaai.app.voice.VoicePlaybackStatus
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ganaai.app.R
import com.ganaai.app.data.db.ConversationEntity
import com.ganaai.app.ui.theme.BeakOrangeDeep
import com.ganaai.app.ui.theme.CreamBottom
import com.ganaai.app.ui.theme.HelmetBlue
import com.ganaai.app.ui.theme.HelmetBlueDark
import com.ganaai.app.ui.theme.HelmetBlueSoft
import com.ganaai.app.ui.theme.InkNavy
import com.ganaai.app.ui.theme.SkyMid
import com.ganaai.app.ui.theme.SkyTop
import com.ganaai.app.ui.theme.SlateMuted
import com.ganaai.app.ui.theme.SoftDivider
import com.ganaai.app.ui.theme.SurfaceWhite
import java.text.DateFormat
import java.util.Date

/**
 * Local chat history screen backed by Room (SQLite).
 * Supports create, search, open thread, and delete.
 */
@Composable
fun HistoryScreen(
    conversations: List<ConversationEntity>,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onCreateConversation: () -> Unit,
    onOpenConversation: (ConversationEntity) -> Unit,
    onDeleteConversation: (Long) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(SkyTop, SkyMid, CreamBottom))),
    ) {
        GanaAmbientBackground()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp, bottom = 12.dp),
            ) {
                Column {
                    Text(
                        text = "Chat History",
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Text(
                        text = "Stored privately on your phone",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }

                Button(
                    onClick = onCreateConversation,
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = HelmetBlue,
                        contentColor = SurfaceWhite,
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("New", fontWeight = FontWeight.SemiBold)
                }
            }

            // Search bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                singleLine = true,
                placeholder = { Text("Search conversations…", color = SlateMuted) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = SlateMuted) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(Icons.Rounded.Clear, contentDescription = "Clear search", tint = SlateMuted)
                        }
                    }
                },
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = SurfaceWhite.copy(alpha = 0.94f),
                    unfocusedContainerColor = SurfaceWhite.copy(alpha = 0.88f),
                    focusedBorderColor = HelmetBlue,
                    unfocusedBorderColor = SoftDivider,
                    focusedTextColor = InkNavy,
                    unfocusedTextColor = InkNavy,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(12.dp))

            if (conversations.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "${conversations.size} saved",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    )
                    TextButton(onClick = onClearAll) {
                        Text("Clear all", color = BeakOrangeDeep, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (conversations.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(bottom = 24.dp),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.pipo_idle),
                            contentDescription = null,
                            modifier = Modifier
                                .size(92.dp)
                                .clip(CircleShape)
                                .background(HelmetBlueSoft.copy(alpha = 0.8f))
                                .padding(10.dp),
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = if (searchQuery.isBlank()) "No conversations yet" else "No matching chats",
                            style = MaterialTheme.typography.titleLarge,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (searchQuery.isBlank()) {
                                "Talk or type to Pipo on Home, or tap New to start a saved chat thread."
                            } else {
                                "Try a different keyword or clear the search box."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 20.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    items(items = conversations, key = { it.id }) { conversation ->
                        Surface(
                            onClick = { onOpenConversation(conversation) },
                            shape = RoundedCornerShape(18.dp),
                            color = SurfaceWhite.copy(alpha = 0.92f),
                            border = BorderStroke(1.dp, SoftDivider),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(HelmetBlueSoft),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ChatBubbleOutline,
                                        contentDescription = null,
                                        tint = HelmetBlueDark,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = conversation.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = dateFormat.format(Date(conversation.updatedAt)),
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                                IconButton(onClick = { onDeleteConversation(conversation.id) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete conversation",
                                        tint = SlateMuted,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Full thread view for reading any saved conversation from Room.
 */
@Composable
fun ConversationDetailScreen(
    title: String,
    messages: List<com.ganaai.app.data.db.MessageEntity>,
    onBack: () -> Unit,
    onContinueInChat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val timeFormat = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }
    val voicePlayer = remember(context) { GeminiVoicePlayer(context) }
    val playbackState by voicePlayer.state.collectAsStateWithLifecycle()

    DisposableEffect(voicePlayer) {
        onDispose { voicePlayer.release() }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(SkyTop, SkyMid, CreamBottom))),
    ) {
        GanaAmbientBackground()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 10.dp),
            ) {
                IconButton(
                    onClick = {
                        voicePlayer.stop()
                        onBack()
                    },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(SurfaceWhite.copy(alpha = 0.88f)),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Clear,
                        contentDescription = "Back",
                        tint = HelmetBlueDark,
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = title.ifBlank { "Conversation" },
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        voicePlayer.stop()
                        onContinueInChat()
                    },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = HelmetBlue,
                        contentColor = SurfaceWhite,
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text("Continue", fontWeight = FontWeight.SemiBold)
                }
            }

            if (messages.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    Text(
                        text = "No messages in this conversation yet. Tap Continue to chat with Pipo.",
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    items(items = messages, key = { it.id }) { msg ->
                        val isUser = msg.role.equals("user", ignoreCase = true)
                        Column(
                            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(
                                        topStart = 18.dp,
                                        topEnd = 18.dp,
                                        bottomStart = if (isUser) 18.dp else 4.dp,
                                        bottomEnd = if (isUser) 4.dp else 18.dp,
                                    ),
                                    color = if (isUser) HelmetBlue else SurfaceWhite.copy(alpha = 0.94f),
                                    border = if (isUser) null else BorderStroke(1.dp, SoftDivider),
                                    shadowElevation = 2.dp,
                                    modifier = Modifier.weight(1f, fill = false),
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                        Text(
                                            text = msg.content,
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                color = if (isUser) SurfaceWhite else InkNavy,
                                            ),
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = timeFormat.format(Date(msg.createdAt)),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                color = if (isUser) SurfaceWhite.copy(alpha = 0.72f) else SlateMuted,
                                            ),
                                        )
                                    }
                                }
                                if (!isUser) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    MessageSpeakerButton(
                                        messageId = msg.id,
                                        playbackState = playbackState,
                                        onClick = { voicePlayer.toggleOrPlay(msg.id, msg.content) },
                                    )
                                }
                            }
                            if (!isUser) {
                                MessagePlaybackBar(
                                    messageId = msg.id,
                                    playbackState = playbackState,
                                    onPauseOrResume = {
                                        if (playbackState.status == VoicePlaybackStatus.PLAYING) {
                                            voicePlayer.pause()
                                        } else {
                                            voicePlayer.resume()
                                        }
                                    },
                                    onReplay = { voicePlayer.replay(msg.id, msg.content) },
                                    onStop = { voicePlayer.stop() },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
