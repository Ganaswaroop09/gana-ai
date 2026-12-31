package com.ganaai.app.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.ganaai.app.R
import com.ganaai.app.data.firebase.FirebaseAuthManager
import com.ganaai.app.data.firebase.FirestoreSyncRepository
import com.ganaai.app.data.prefs.GanaPreferences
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
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.launch

@Composable
fun WelcomeScreen(
    authManager: FirebaseAuthManager,
    firestoreSync: FirestoreSyncRepository,
    preferences: GanaPreferences,
    onNavigateLogin: () -> Unit,
    onNavigateSignUp: () -> Unit,
    onAuthSuccess: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isGoogleLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(SkyTop, SkyMid, CreamBottom))),
    ) {
        GanaAmbientBackground()

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp),
        ) {
            Image(
                painter = painterResource(id = R.drawable.pipo_idle),
                contentDescription = "Pipo mascot",
                modifier = Modifier
                    .size(148.dp)
                    .clip(CircleShape)
                    .background(SurfaceWhite.copy(alpha = 0.72f))
                    .padding(14.dp),
            )
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = "Welcome to Gana AI",
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Sign in to chat with Pipo and keep your conversations and voice settings synced securely.",
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(28.dp))

            if (!errorMessage.isNullOrBlank()) {
                Text(
                    text = errorMessage.orEmpty(),
                    style = MaterialTheme.typography.bodySmall.copy(color = Color(0xFFB33822)),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }

            GoogleSignInButton(
                isLoading = isGoogleLoading,
                enabled = !isGoogleLoading,
                onClick = {
                    isGoogleLoading = true
                    errorMessage = null
                    scope.launch {
                        signInWithGoogle(
                            context = context,
                            authManager = authManager,
                            firestoreSync = firestoreSync,
                            preferences = preferences,
                        ).fold(
                            onSuccess = {
                                isGoogleLoading = false
                                onAuthSuccess()
                            },
                            onFailure = { err ->
                                isGoogleLoading = false
                                errorMessage = err.message
                            },
                        )
                    }
                },
            )

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = onNavigateSignUp,
                enabled = !isGoogleLoading,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = HelmetBlue,
                    contentColor = SurfaceWhite,
                ),
                contentPadding = PaddingValues(vertical = 14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Create Account with Email", fontWeight = FontWeight.SemiBold)
            }

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedButton(
                onClick = onNavigateLogin,
                enabled = !isGoogleLoading,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.2.dp, HelmetBlue),
                contentPadding = PaddingValues(vertical = 14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Log In with Email", color = HelmetBlueDark, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun LoginScreen(
    authManager: FirebaseAuthManager,
    firestoreSync: FirestoreSyncRepository,
    preferences: GanaPreferences,
    onBack: () -> Unit,
    onNavigateSignUp: () -> Unit,
    onAuthSuccess: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var isGoogleLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }
    var showResetDialog by remember { mutableStateOf(false) }

    AuthScreenShell(title = "Log In", onBack = onBack, modifier = modifier) {
        AuthTextField(
            value = email,
            onValueChange = { email = it; errorMessage = null },
            label = "Email",
            leadingIcon = Icons.Rounded.Email,
            keyboardType = KeyboardType.Email,
        )
        Spacer(modifier = Modifier.height(12.dp))
        AuthPasswordField(
            value = password,
            onValueChange = { password = it; errorMessage = null },
            label = "Password",
            visible = passwordVisible,
            onToggleVisible = { passwordVisible = !passwordVisible },
            imeAction = ImeAction.Done,
        )

        Row(
            horizontalArrangement = Arrangement.End,
            modifier = Modifier.fillMaxWidth(),
        ) {
            TextButton(onClick = { showResetDialog = true }) {
                Text("Forgot password?", color = HelmetBlueDark, fontWeight = FontWeight.Medium)
            }
        }

        if (!errorMessage.isNullOrBlank()) {
            Text(
                text = errorMessage.orEmpty(),
                style = MaterialTheme.typography.bodySmall.copy(color = Color(0xFFB33822)),
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        if (!infoMessage.isNullOrBlank()) {
            Text(
                text = infoMessage.orEmpty(),
                style = MaterialTheme.typography.bodySmall.copy(color = Color(0xFF1D6F42)),
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        Button(
            onClick = {
                isLoading = true
                errorMessage = null
                infoMessage = null
                scope.launch {
                    val result = authManager.signInWithEmail(email, password)
                    result.fold(
                        onSuccess = { user ->
                            firestoreSync.syncUserProfile(user = user, preferences = preferences)
                            isLoading = false
                            onAuthSuccess()
                        },
                        onFailure = { err ->
                            isLoading = false
                            errorMessage = err.message
                        },
                    )
                }
            },
            enabled = !isLoading && !isGoogleLoading,
            shape = RoundedCornerShape(999.dp),
            colors = ButtonDefaults.buttonColors(containerColor = HelmetBlue, contentColor = SurfaceWhite),
            contentPadding = PaddingValues(vertical = 14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (isLoading) {
                CircularProgressIndicator(strokeWidth = 2.dp, color = SurfaceWhite, modifier = Modifier.size(18.dp))
            } else {
                Text("Log In", fontWeight = FontWeight.SemiBold)
            }
        }

        OrDivider()

        GoogleSignInButton(
            isLoading = isGoogleLoading,
            enabled = !isLoading && !isGoogleLoading,
            onClick = {
                isGoogleLoading = true
                errorMessage = null
                infoMessage = null
                scope.launch {
                    signInWithGoogle(
                        context = context,
                        authManager = authManager,
                        firestoreSync = firestoreSync,
                        preferences = preferences,
                    ).fold(
                        onSuccess = {
                            isGoogleLoading = false
                            onAuthSuccess()
                        },
                        onFailure = { err ->
                            isGoogleLoading = false
                            errorMessage = err.message
                        },
                    )
                }
            },
        )

        Spacer(modifier = Modifier.height(10.dp))
        TextButton(onClick = onNavigateSignUp) {
            Text("Don't have an account? Create one", color = HelmetBlueDark)
        }
    }

    if (showResetDialog) {
        var resetEmail by remember { mutableStateOf(email) }
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            containerColor = SurfaceWhite,
            title = { Text("Reset Password", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column {
                    Text(
                        "Enter your account email and we'll send a password reset link.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    AuthTextField(
                        value = resetEmail,
                        onValueChange = { resetEmail = it },
                        label = "Email",
                        leadingIcon = Icons.Rounded.Email,
                        keyboardType = KeyboardType.Email,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showResetDialog = false
                        scope.launch {
                            authManager.sendPasswordReset(resetEmail).fold(
                                onSuccess = { infoMessage = "Password reset email sent. Check your inbox." },
                                onFailure = { err -> errorMessage = err.message },
                            )
                        }
                    },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = HelmetBlue, contentColor = SurfaceWhite),
                ) {
                    Text("Send Link")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text("Cancel", color = SlateMuted)
                }
            },
        )
    }
}

@Composable
fun SignUpScreen(
    authManager: FirebaseAuthManager,
    firestoreSync: FirestoreSyncRepository,
    preferences: GanaPreferences,
    onBack: () -> Unit,
    onNavigateLogin: () -> Unit,
    onAuthSuccess: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var isGoogleLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AuthScreenShell(title = "Create Account", onBack = onBack, modifier = modifier) {
        AuthTextField(
            value = name,
            onValueChange = { name = it; errorMessage = null },
            label = "Display name",
            leadingIcon = Icons.Rounded.Person,
            keyboardType = KeyboardType.Text,
        )
        Spacer(modifier = Modifier.height(12.dp))
        AuthTextField(
            value = email,
            onValueChange = { email = it; errorMessage = null },
            label = "Email",
            leadingIcon = Icons.Rounded.Email,
            keyboardType = KeyboardType.Email,
        )
        Spacer(modifier = Modifier.height(12.dp))
        AuthPasswordField(
            value = password,
            onValueChange = { password = it; errorMessage = null },
            label = "Password (min 6 chars)",
            visible = passwordVisible,
            onToggleVisible = { passwordVisible = !passwordVisible },
            imeAction = ImeAction.Next,
        )
        Spacer(modifier = Modifier.height(12.dp))
        AuthPasswordField(
            value = confirmPassword,
            onValueChange = { confirmPassword = it; errorMessage = null },
            label = "Confirm password",
            visible = passwordVisible,
            onToggleVisible = { passwordVisible = !passwordVisible },
            imeAction = ImeAction.Done,
        )

        Spacer(modifier = Modifier.height(10.dp))
        if (!errorMessage.isNullOrBlank()) {
            Text(
                text = errorMessage.orEmpty(),
                style = MaterialTheme.typography.bodySmall.copy(color = Color(0xFFB33822)),
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        Button(
            onClick = {
                if (password != confirmPassword) {
                    errorMessage = "Passwords do not match."
                    return@Button
                }
                isLoading = true
                errorMessage = null
                scope.launch {
                    val result = authManager.signUpWithEmail(name, email, password)
                    result.fold(
                        onSuccess = { user ->
                            firestoreSync.syncUserProfile(
                                user = user,
                                displayNameOverride = name.trim(),
                                preferences = preferences,
                            )
                            firestoreSync.syncVoiceSettings(preferences)
                            isLoading = false
                            onAuthSuccess()
                        },
                        onFailure = { err ->
                            isLoading = false
                            errorMessage = err.message
                        },
                    )
                }
            },
            enabled = !isLoading && !isGoogleLoading,
            shape = RoundedCornerShape(999.dp),
            colors = ButtonDefaults.buttonColors(containerColor = HelmetBlue, contentColor = SurfaceWhite),
            contentPadding = PaddingValues(vertical = 14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (isLoading) {
                CircularProgressIndicator(strokeWidth = 2.dp, color = SurfaceWhite, modifier = Modifier.size(18.dp))
            } else {
                Text("Create Account", fontWeight = FontWeight.SemiBold)
            }
        }

        OrDivider()

        GoogleSignInButton(
            isLoading = isGoogleLoading,
            enabled = !isLoading && !isGoogleLoading,
            onClick = {
                isGoogleLoading = true
                errorMessage = null
                scope.launch {
                    signInWithGoogle(
                        context = context,
                        authManager = authManager,
                        firestoreSync = firestoreSync,
                        preferences = preferences,
                    ).fold(
                        onSuccess = {
                            isGoogleLoading = false
                            onAuthSuccess()
                        },
                        onFailure = { err ->
                            isGoogleLoading = false
                            errorMessage = err.message
                        },
                    )
                }
            },
        )

        Spacer(modifier = Modifier.height(10.dp))
        TextButton(onClick = onNavigateLogin) {
            Text("Already have an account? Log in", color = HelmetBlueDark)
        }
    }
}

@Composable
fun ProfileScreen(
    user: FirebaseUser?,
    authManager: FirebaseAuthManager,
    firestoreSync: FirestoreSyncRepository,
    onBack: () -> Unit,
    onOpenWelcome: () -> Unit,
    onSignedOut: () -> Unit,
    /** Runs before the Firebase session is dropped, so queued cloud writes can land. */
    onBeforeSignOut: suspend () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var syncedConversations by remember { mutableStateOf<Int?>(null) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(user?.uid) {
        if (user != null) {
            firestoreSync.fetchConversationCount().onSuccess { count ->
                syncedConversations = count
            }
        }
    }

    AuthScreenShell(title = "Account & Profile", onBack = onBack, modifier = modifier) {
        if (user == null) {
            Icon(
                imageVector = Icons.Rounded.AccountCircle,
                contentDescription = null,
                tint = HelmetBlueDark,
                modifier = Modifier.size(72.dp),
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Not signed in",
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Sign in to sync your conversations and Pipo voice settings securely with Cloud Firestore.",
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = onOpenWelcome,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(containerColor = HelmetBlue, contentColor = SurfaceWhite),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Sign In / Create Account", fontWeight = FontWeight.SemiBold)
            }
        } else {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = SurfaceWhite.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, SoftDivider),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(HelmetBlueSoft),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = null,
                                tint = HelmetBlueDark,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = user.displayName?.takeIf { it.isNotBlank() } ?: "Gana AI User",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = user.email.orEmpty(),
                                style = MaterialTheme.typography.bodySmall.copy(color = SlateMuted),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDone,
                            contentDescription = null,
                            tint = Color(0xFF1D6F42),
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (syncedConversations != null) {
                                "Cloud Firestore active · $syncedConversations synced chat(s)"
                            } else {
                                "Cloud Firestore active (project: gana-ai)"
                            },
                            style = MaterialTheme.typography.bodySmall.copy(color = InkNavy),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            if (!statusMsg.isNullOrBlank()) {
                Text(
                    text = statusMsg.orEmpty(),
                    style = MaterialTheme.typography.bodySmall.copy(color = HelmetBlueDark),
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }

            OutlinedButton(
                onClick = {
                    val email = user.email.orEmpty()
                    scope.launch {
                        authManager.sendPasswordReset(email).fold(
                            onSuccess = { statusMsg = "Password reset link sent to $email." },
                            onFailure = { err -> statusMsg = err.message },
                        )
                    }
                },
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, SoftDivider),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Send Password Reset Email", color = HelmetBlueDark, fontWeight = FontWeight.Medium)
            }

            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = {
                    scope.launch {
                        // The session has to still exist while queued writes flush, so this runs
                        // before signOut, not after.
                        onBeforeSignOut()
                        authManager.signOut()
                        onSignedOut()
                    }
                },
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFFFEAE6),
                    contentColor = BeakOrangeDeep,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Log Out", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun AuthScreenShell(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(SkyTop, SkyMid, CreamBottom))),
    ) {
        GanaAmbientBackground()

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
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
                Text(text = title, style = MaterialTheme.typography.titleLarge)
            }
            Spacer(modifier = Modifier.height(24.dp))
            content()
        }
    }
}

@Composable
private fun AuthTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector,
    keyboardType: KeyboardType,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        label = { Text(label) },
        leadingIcon = { Icon(leadingIcon, contentDescription = null, tint = HelmetBlueDark) },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Next),
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = SurfaceWhite.copy(alpha = 0.96f),
            unfocusedContainerColor = SurfaceWhite.copy(alpha = 0.88f),
            focusedBorderColor = HelmetBlue,
            unfocusedBorderColor = SoftDivider,
            focusedTextColor = InkNavy,
            unfocusedTextColor = InkNavy,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun AuthPasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    visible: Boolean,
    onToggleVisible: () -> Unit,
    imeAction: ImeAction,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        label = { Text(label) },
        leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null, tint = HelmetBlueDark) },
        trailingIcon = {
            IconButton(onClick = onToggleVisible) {
                Icon(
                    imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    contentDescription = "Toggle password visibility",
                    tint = SlateMuted,
                )
            }
        },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = imeAction),
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = SurfaceWhite.copy(alpha = 0.96f),
            unfocusedContainerColor = SurfaceWhite.copy(alpha = 0.88f),
            focusedBorderColor = HelmetBlue,
            unfocusedBorderColor = SoftDivider,
            focusedTextColor = InkNavy,
            unfocusedTextColor = InkNavy,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun OrDivider() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
    ) {
        HorizontalDivider(modifier = Modifier.weight(1f), color = SoftDivider)
        Text(
            text = "  or  ",
            style = MaterialTheme.typography.bodySmall.copy(color = SlateMuted),
        )
        HorizontalDivider(modifier = Modifier.weight(1f), color = SoftDivider)
    }
}

@Composable
private fun GoogleSignInButton(
    isLoading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.2.dp, SoftDivider),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = SurfaceWhite.copy(alpha = 0.96f),
            contentColor = InkNavy,
        ),
        contentPadding = PaddingValues(vertical = 13.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                strokeWidth = 2.dp,
                color = HelmetBlue,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text("Signing in with Google…", fontWeight = FontWeight.SemiBold, color = InkNavy)
        } else {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFF1F3F4)),
            ) {
                Text(
                    text = "G",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFF4285F4),
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Text("Continue with Google", fontWeight = FontWeight.SemiBold, color = InkNavy)
        }
    }
}

private suspend fun signInWithGoogle(
    context: Context,
    authManager: FirebaseAuthManager,
    firestoreSync: FirestoreSyncRepository,
    preferences: GanaPreferences,
): Result<FirebaseUser> {
    // default_web_client_id is generated by the google-services plugin. That plugin is
    // optional here (see app/build.gradle.kts), so the id is resolved at runtime instead
    // of being referenced as a compile-time resource that may not exist.
    val webClientId = context.resources
        .getIdentifier("default_web_client_id", "string", context.packageName)
        .takeIf { it != 0 }
        ?.let { resId -> runCatching { context.getString(resId) }.getOrNull() }
        ?.takeIf { it.isNotBlank() }
        ?: return Result.failure(
            IllegalStateException(
                "Google Sign-In is not configured yet (missing default_web_client_id in google-services.json).",
            ),
        )

    val activityContext = context.findActivity() ?: context
    val credentialManager = CredentialManager.create(activityContext)
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(false)
        .setServerClientId(webClientId)
        .setAutoSelectEnabled(false)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()

    val idToken = try {
        val response = credentialManager.getCredential(
            request = request,
            context = activityContext,
        )
        val credential = response.credential
        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            GoogleIdTokenCredential.createFrom(credential.data).idToken
        } else {
            return Result.failure(IllegalStateException("Unexpected credential type returned by Google."))
        }
    } catch (_: GetCredentialCancellationException) {
        return Result.failure(IllegalStateException("Google sign-in canceled."))
    } catch (_: NoCredentialException) {
        return Result.failure(
            IllegalStateException(
                "No Google account available for sign-in. Make sure a Google account is added on your phone and this app's SHA-1 is registered in Firebase.",
            ),
        )
    } catch (e: GoogleIdTokenParsingException) {
        return Result.failure(IllegalStateException("Could not parse Google sign-in token."))
    } catch (e: GetCredentialException) {
        return Result.failure(
            IllegalStateException(e.errorMessage?.toString() ?: "Google sign-in failed. Please try again."),
        )
    } catch (e: Exception) {
        return Result.failure(IllegalStateException(e.localizedMessage ?: "Google sign-in failed."))
    }

    return authManager.signInWithGoogleIdToken(idToken).onSuccess { user ->
        firestoreSync.syncUserProfile(user = user, preferences = preferences)
        firestoreSync.syncVoiceSettings(preferences)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
