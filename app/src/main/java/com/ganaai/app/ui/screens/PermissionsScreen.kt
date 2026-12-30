package com.ganaai.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.ScreenshotMonitor
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ganaai.app.overlay.PipoActivationState
import com.ganaai.app.ui.components.PermissionStatusHelper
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

/**
 * Dedicated Permissions & Privacy screen explaining why Pipo needs each permission
 * and letting the user grant or revoke them through Android system settings.
 * Refreshes live statuses automatically whenever returning from Settings.
 */
@Composable
fun PermissionsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var snapshot by remember { mutableStateOf(PermissionStatusHelper.readSnapshot(context)) }

    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        snapshot = PermissionStatusHelper.readSnapshot(context)
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        snapshot = PermissionStatusHelper.readSnapshot(context)
    }

    val contactsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        snapshot = PermissionStatusHelper.readSnapshot(context)
    }

    val callPhoneLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        snapshot = PermissionStatusHelper.readSnapshot(context)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                snapshot = PermissionStatusHelper.readSnapshot(context)
                PipoActivationState.requestTileUpdate(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(SkyTop, SkyMid, CreamBottom))),
    ) {
        GanaAmbientBackground()

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp),
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(SurfaceWhite.copy(alpha = 0.88f)),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = HelmetBlueDark,
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Permissions & Privacy",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = "You stay in control of every access",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }

            item {
                Row(
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(DuckYellowSoft)
                        .padding(14.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = HelmetBlueDark,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Pipo stays hidden until you activate him from Quick Settings. No background microphone listening, no screen capture, and no idle AI requests.",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = InkNavy,
                            fontWeight = FontWeight.Medium,
                        ),
                    )
                }
            }

            // 1. Display over other apps (Overlay)
            item {
                PermissionCard(
                    icon = Icons.Rounded.Layers,
                    iconBg = HelmetBlueSoft,
                    iconTint = HelmetBlue,
                    title = "Display over other apps",
                    statusLabel = if (snapshot.overlayGranted) "Allowed" else "Needed",
                    isGranted = snapshot.overlayGranted,
                    reason = "Lets Pipo appear on demand over apps like YouTube or Chrome when you tap the Quick Settings tile. Removed immediately when dismissed.",
                    primaryLabel = if (snapshot.overlayGranted) "Manage / Revoke" else "Allow in Settings",
                    isPrimaryOutlined = snapshot.overlayGranted,
                    onPrimaryClick = { PermissionStatusHelper.openOverlaySettings(context) },
                )
            }

            // 2. Microphone
            item {
                PermissionCard(
                    icon = Icons.Rounded.Mic,
                    iconBg = Color(0xFFFFEFE3),
                    iconTint = BeakOrange,
                    title = "Microphone",
                    statusLabel = if (snapshot.microphoneGranted) "Allowed" else "Not granted",
                    isGranted = snapshot.microphoneGranted,
                    reason = "Used only when you explicitly tap Voice Assistant (Stage 4). Never listens continuously or in the background.",
                    primaryLabel = if (snapshot.microphoneGranted) "Manage / Revoke" else "Allow",
                    isPrimaryOutlined = snapshot.microphoneGranted,
                    onPrimaryClick = {
                        if (snapshot.microphoneGranted) {
                            PermissionStatusHelper.openAppDetailsSettings(context)
                        } else {
                            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    secondaryLabel = if (!snapshot.microphoneGranted) "App Settings" else null,
                    onSecondaryClick = if (!snapshot.microphoneGranted) {
                        { PermissionStatusHelper.openAppDetailsSettings(context) }
                    } else {
                        null
                    },
                )
            }

            // 3. Notifications
            item {
                PermissionCard(
                    icon = Icons.Rounded.Notifications,
                    iconBg = HelmetBlueSoft,
                    iconTint = HelmetBlueDark,
                    title = "Notifications",
                    statusLabel = if (snapshot.notificationsGranted) "Allowed" else "Off",
                    isGranted = snapshot.notificationsGranted,
                    reason = "Shows the quiet \"Pipo is active · Dismiss\" control while the floating overlay is on screen. Nothing is posted when Pipo is hidden.",
                    primaryLabel = if (snapshot.notificationsGranted) "Manage / Revoke" else "Allow",
                    isPrimaryOutlined = snapshot.notificationsGranted,
                    onPrimaryClick = {
                        if (snapshot.notificationsGranted) {
                            PermissionStatusHelper.openNotificationSettings(context)
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            PermissionStatusHelper.openNotificationSettings(context)
                        }
                    },
                    secondaryLabel = if (!snapshot.notificationsGranted) "Settings" else null,
                    onSecondaryClick = if (!snapshot.notificationsGranted) {
                        { PermissionStatusHelper.openNotificationSettings(context) }
                    } else {
                        null
                    },
                )
            }

            // 4. Contacts (for Pipo Communication Assistant — on-device only)
            item {
                PermissionCard(
                    icon = Icons.Rounded.Contacts,
                    iconBg = HelmetBlueSoft,
                    iconTint = HelmetBlue,
                    title = "Contacts (WhatsApp & Calls)",
                    statusLabel = if (snapshot.contactsGranted) "Allowed" else "Needed for calls/WhatsApp",
                    isGranted = if (snapshot.contactsGranted) true else null,
                    reason = "Read only on your phone when you ask Pipo to call or message a contact. Contacts are never uploaded to any server. Always asks for confirmation before calling or opening WhatsApp.",
                    primaryLabel = if (snapshot.contactsGranted) "Manage / Revoke" else "Allow",
                    isPrimaryOutlined = snapshot.contactsGranted,
                    onPrimaryClick = {
                        if (snapshot.contactsGranted) {
                            PermissionStatusHelper.openAppDetailsSettings(context)
                        } else {
                            contactsLauncher.launch(Manifest.permission.READ_CONTACTS)
                        }
                    },
                    secondaryLabel = if (!snapshot.contactsGranted) "App Settings" else null,
                    onSecondaryClick = if (!snapshot.contactsGranted) {
                        { PermissionStatusHelper.openAppDetailsSettings(context) }
                    } else {
                        null
                    },
                )
            }

            // 5. Phone calls (optional — falls back to dialer if denied)
            item {
                PermissionCard(
                    icon = Icons.Rounded.Call,
                    iconBg = Color(0xFFE8F7EE),
                    iconTint = Color(0xFF1DB954),
                    title = "Phone calls (Direct calling)",
                    statusLabel = if (snapshot.callPhoneGranted) "Allowed" else "Optional",
                    isGranted = if (snapshot.callPhoneGranted) true else null,
                    reason = "Optional. Used only after you confirm a call by voice. If not allowed, Pipo safely opens the dialer with the number prefilled instead.",
                    primaryLabel = if (snapshot.callPhoneGranted) "Manage / Revoke" else "Allow",
                    isPrimaryOutlined = snapshot.callPhoneGranted,
                    onPrimaryClick = {
                        if (snapshot.callPhoneGranted) {
                            PermissionStatusHelper.openAppDetailsSettings(context)
                        } else {
                            callPhoneLauncher.launch(Manifest.permission.CALL_PHONE)
                        }
                    },
                    secondaryLabel = if (!snapshot.callPhoneGranted) "App Settings" else null,
                    onSecondaryClick = if (!snapshot.callPhoneGranted) {
                        { PermissionStatusHelper.openAppDetailsSettings(context) }
                    } else {
                        null
                    },
                )
            }

            // 6. Usage Access (optional game auto-hide)
            item {
                PermissionCard(
                    icon = Icons.Rounded.SportsEsports,
                    iconBg = Color(0xFFFFEFE3),
                    iconTint = BeakOrange,
                    title = "Usage access (App & game awareness)",
                    statusLabel = if (snapshot.usageAccessGranted) "Allowed" else "Optional",
                    isGranted = if (snapshot.usageAccessGranted) true else null,
                    reason = "Optional. Checked only while voice listening is active so Pipo can detect the open app (for in-app search like YouTube) and auto-hide when a game opens. Never reads screen text or passwords.",
                    primaryLabel = if (snapshot.usageAccessGranted) "Manage / Revoke" else "Open Usage Access",
                    isPrimaryOutlined = true,
                    onPrimaryClick = { PermissionStatusHelper.openUsageAccessSettings(context) },
                )
            }

            // 5. Screen Capture (per-use system dialog)
            item {
                PermissionCard(
                    icon = Icons.Rounded.ScreenshotMonitor,
                    iconBg = DuckYellowSoft,
                    iconTint = InkNavy,
                    title = "Screen capture (Ask About Screen)",
                    statusLabel = "Asked each time",
                    isGranted = null,
                    reason = "Android has no permanent toggle for screen capture. Each time you tap Ask Pipo About My Screen, the system asks your permission before capturing one single frame. Banking, UPI, password, and DRM apps stay protected.",
                    primaryLabel = null,
                    onPrimaryClick = null,
                )
            }

            // Quick Settings tile tip
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = SurfaceWhite.copy(alpha = 0.93f),
                    border = BorderStroke(1.dp, SoftDivider),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier.padding(16.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(HelmetBlueSoft),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Widgets,
                                contentDescription = null,
                                tint = HelmetBlueDark,
                                modifier = Modifier.size(21.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Add the Quick Settings tile",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Swipe down twice from the top of your screen, tap the Edit (pencil) icon, and drag the \"Pipo\" tile into your active panel.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }

            // OEM battery saver note
            item {
                PermissionCard(
                    icon = Icons.Rounded.BatterySaver,
                    iconBg = Color(0xFFFFEFE3),
                    iconTint = BeakOrange,
                    title = "Battery settings tip",
                    statusLabel = "Optional",
                    isGranted = null,
                    reason = "On phones from Xiaomi, OnePlus, Realme, Vivo, or Samsung, strict battery savers can close short-lived overlays. You can inspect Gana AI's battery mode manually in App Info.",
                    primaryLabel = "Open App Info",
                    isPrimaryOutlined = true,
                    onPrimaryClick = { PermissionStatusHelper.openAppDetailsSettings(context) },
                )
            }

            item { Spacer(modifier = Modifier.height(8.dp)) }
        }
    }
}

@Composable
private fun PermissionCard(
    icon: ImageVector,
    iconBg: Color,
    iconTint: Color,
    title: String,
    statusLabel: String,
    isGranted: Boolean?,
    reason: String,
    primaryLabel: String?,
    onPrimaryClick: (() -> Unit)?,
    isPrimaryOutlined: Boolean = false,
    secondaryLabel: String? = null,
    onSecondaryClick: (() -> Unit)? = null,
) {
    val (badgeBg, badgeText) = when (isGranted) {
        true -> Color(0xFFDDF5E6) to Color(0xFF1D6F42)
        false -> Color(0xFFFFEFE3) to Color(0xFFC24E11)
        null -> HelmetBlueSoft to HelmetBlueDark
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = SurfaceWhite.copy(alpha = 0.94f),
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
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(iconBg),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(21.dp),
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = badgeText,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(badgeBg)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = reason,
                style = MaterialTheme.typography.bodyMedium,
            )

            if (primaryLabel != null && onPrimaryClick != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isPrimaryOutlined) {
                        OutlinedButton(
                            onClick = onPrimaryClick,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, HelmetBlue.copy(alpha = 0.4f)),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Text(primaryLabel, color = HelmetBlueDark, fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        Button(
                            onClick = onPrimaryClick,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = HelmetBlue,
                                contentColor = SurfaceWhite,
                            ),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Text(primaryLabel, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    if (secondaryLabel != null && onSecondaryClick != null) {
                        OutlinedButton(
                            onClick = onSecondaryClick,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, SoftDivider),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Text(secondaryLabel, color = InkNavy, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}
