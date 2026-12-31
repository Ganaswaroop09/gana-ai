package com.ganaai.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.ganaai.app.ai.GeminiClient
import com.ganaai.app.data.prefs.GanaPreferences
import com.ganaai.app.ui.navigation.GanaDestination
import com.ganaai.app.ui.screens.AskAboutScreen
import com.ganaai.app.ui.screens.ConversationDetailScreen
import com.ganaai.app.ui.screens.FeaturesScreen
import com.ganaai.app.ui.screens.HistoryScreen
import com.ganaai.app.ui.screens.HomeScreen
import com.ganaai.app.ui.screens.LoginScreen
import com.ganaai.app.ui.screens.PermissionsScreen
import com.ganaai.app.ui.screens.ProfileScreen
import com.ganaai.app.ui.screens.SettingsScreen
import com.ganaai.app.ui.screens.SignUpScreen
import com.ganaai.app.ui.screens.WelcomeScreen
import com.ganaai.app.ui.theme.GanaAITheme
import com.ganaai.app.ui.theme.HelmetBlue
import com.ganaai.app.ui.theme.HelmetBlueDark
import com.ganaai.app.ui.theme.HelmetBlueSoft
import com.ganaai.app.ui.theme.SkyTop
import com.ganaai.app.ui.theme.SlateMuted
import com.ganaai.app.ui.theme.SurfaceWhite
import com.ganaai.app.updater.UpdateInfo
import com.ganaai.app.updater.UpdateUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var openPermissionsRequest by mutableIntStateOf(0)
    private var openAskScreenRequest by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                Color.TRANSPARENT,
                Color.TRANSPARENT,
            ),
            navigationBarStyle = SystemBarStyle.light(
                Color.TRANSPARENT,
                Color.TRANSPARENT,
            ),
        )
        handleIncomingIntent(intent)
        val app = application as GanaApplication
        setContent {
            GanaAITheme {
                GanaDashboardApp(
                    app = app,
                    openPermissionsSignal = openPermissionsRequest,
                    openAskScreenSignal = openAskScreenRequest,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_PERMISSIONS, false) == true) {
            intent.removeExtra(EXTRA_OPEN_PERMISSIONS)
            openPermissionsRequest++
        }
        if (intent?.getBooleanExtra(EXTRA_OPEN_ASK_SCREEN, false) == true) {
            intent.removeExtra(EXTRA_OPEN_ASK_SCREEN)
            openAskScreenRequest++
        }
    }

    companion object {
        const val EXTRA_OPEN_PERMISSIONS = "com.ganaai.app.extra.OPEN_PERMISSIONS"
        const val EXTRA_OPEN_ASK_SCREEN = "com.ganaai.app.extra.OPEN_ASK_SCREEN"
        const val ROUTE_PERMISSIONS = "permissions"
        const val ROUTE_ASK_SCREEN = "ask_about_screen"
        const val ROUTE_CONVERSATION_DETAIL = "conversation_detail"
        const val ROUTE_WELCOME = "auth_welcome"
        const val ROUTE_LOGIN = "auth_login"
        const val ROUTE_SIGNUP = "auth_signup"
        const val ROUTE_PROFILE = "auth_profile"
    }
}

@Composable
private fun GanaDashboardApp(
    app: GanaApplication,
    openPermissionsSignal: Int,
    openAskScreenSignal: Int,
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val currentUser by app.authManager.currentUser.collectAsStateWithLifecycle()
    val preferences by app.preferencesRepository.preferences.collectAsStateWithLifecycle(
        initialValue = GanaPreferences(),
    )

    var searchQuery by remember { mutableStateOf("") }
    val conversationsFlow = remember(searchQuery) {
        app.chatRepository.searchConversations(searchQuery)
    }
    val conversations by conversationsFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    var activeConversationId by remember { mutableStateOf<Long?>(null) }
    val activeMessagesFlow = remember(activeConversationId) {
        val id = activeConversationId
        if (id != null) app.chatRepository.observeMessages(id) else flowOf(emptyList())
    }
    val activeMessages by activeMessagesFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    var viewingConversationId by remember { mutableStateOf<Long?>(null) }
    val viewingMessagesFlow = remember(viewingConversationId) {
        val id = viewingConversationId
        if (id != null) app.chatRepository.observeMessages(id) else flowOf(emptyList())
    }
    val viewingMessages by viewingMessagesFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    var updateUiState by remember { mutableStateOf<UpdateUiState>(UpdateUiState.Idle) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }

    fun checkForUpdates() {
        downloadJob?.cancel()
        downloadJob = null
        updateUiState = UpdateUiState.Checking
        scope.launch {
            val result = app.updateManager.checkForUpdate()
            updateUiState = result.fold(
                onSuccess = { info ->
                    if (info == null) UpdateUiState.UpToDate else UpdateUiState.Available(info)
                },
                onFailure = { error ->
                    UpdateUiState.Error(error.message ?: "Could not check for updates. Check your internet connection.")
                },
            )
        }
    }

    fun installVerifiedUpdate(info: UpdateInfo) {
        if (!app.updateManager.canRequestPackageInstalls()) {
            updateUiState = UpdateUiState.NeedsInstallPermission(info)
            return
        }
        app.updateManager.launchInstaller().onFailure { error ->
            updateUiState = UpdateUiState.Error(error.message ?: "Could not open Android's installer.")
        }
    }

    fun downloadUpdate(info: UpdateInfo) {
        downloadJob?.cancel()
        updateUiState = UpdateUiState.Downloading(info, progress = 0f, downloadedBytes = 0L)
        downloadJob = scope.launch {
            try {
                val result = app.updateManager.downloadAndVerify(info) { progress, downloaded ->
                    updateUiState = UpdateUiState.Downloading(info, progress, downloaded)
                }
                result.fold(
                    onSuccess = {
                        if (app.updateManager.canRequestPackageInstalls()) {
                            updateUiState = UpdateUiState.ReadyToInstall(info)
                            installVerifiedUpdate(info)
                        } else {
                            updateUiState = UpdateUiState.NeedsInstallPermission(info)
                        }
                    },
                    onFailure = { error ->
                        updateUiState = UpdateUiState.Error(error.message ?: "Update download failed verification.")
                    },
                )
            } catch (_: CancellationException) {
                updateUiState = UpdateUiState.Available(info)
            } finally {
                downloadJob = null
            }
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: GanaDestination.HOME.route
    val showBottomBar = currentRoute != MainActivity.ROUTE_PERMISSIONS &&
        currentRoute != MainActivity.ROUTE_ASK_SCREEN &&
        currentRoute != MainActivity.ROUTE_CONVERSATION_DETAIL &&
        currentRoute != MainActivity.ROUTE_WELCOME &&
        currentRoute != MainActivity.ROUTE_LOGIN &&
        currentRoute != MainActivity.ROUTE_SIGNUP &&
        currentRoute != MainActivity.ROUTE_PROFILE

    LaunchedEffect(openPermissionsSignal) {
        if (openPermissionsSignal > 0) {
            navController.navigate(MainActivity.ROUTE_PERMISSIONS) {
                launchSingleTop = true
            }
        }
    }

    LaunchedEffect(openAskScreenSignal) {
        if (openAskScreenSignal > 0) {
            navController.navigate(MainActivity.ROUTE_ASK_SCREEN) {
                launchSingleTop = true
            }
        }
    }

    // Tracks the account whose chats are currently cached, so signing out can wipe the cache
    // without wiping it again on every cold start.
    var cachedOwnerUid by remember { mutableStateOf(currentUser?.uid) }

    LaunchedEffect(currentUser?.uid) {
        val uid = currentUser?.uid
        // Scope every local chat read and write to the signed-in account.
        app.chatRepository.setOwnerUid(uid)
        if (cachedOwnerUid != null && uid == null) {
            // Signed out: drop the previous account's local history so the next person to use
            // this phone cannot open it. The cloud copy is untouched. Queued writes were
            // flushed before sign-out; if that did not finish, say so rather than pretend.
            val flushed = app.chatRepository.purgeLocalCache()
            if (!flushed) {
                snackbarHostState.showSnackbar(
                    "Signed out. Some recent messages may not have finished syncing.",
                )
            }
        }
        cachedOwnerUid = uid
        if (currentUser != null) {
            app.chatRepository.restoreFromCloud()
            app.firestoreSync.fetchVoiceSettings().onSuccess { cloud ->
                if (cloud != null) {
                    cloud.voiceEnabled?.let { enabled ->
                        app.preferencesRepository.setVoiceMuted(!enabled)
                    }
                    cloud.autoPlayVoice?.let { autoPlay ->
                        app.preferencesRepository.setAutoPlayVoice(autoPlay)
                    }
                }
            }
        }
    }

    fun navigateTo(destination: GanaDestination) {
        navController.navigate(destination.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val initialStartDestination = remember {
        // A build without Firebase configuration cannot sign in, so it opens straight into the
        // dashboard in local-only mode instead of a login screen that could never succeed.
        if (app.authManager.isSignedIn || !app.authManager.isAvailable) {
            GanaDestination.HOME.route
        } else {
            MainActivity.ROUTE_WELCOME
        }
    }

    fun enterHomeAfterAuth(message: String) {
        navController.navigate(GanaDestination.HOME.route) {
            popUpTo(0) { inclusive = true }
            launchSingleTop = true
        }
        scope.launch { snackbarHostState.showSnackbar(message) }
    }

    Scaffold(
        containerColor = SkyTop,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(
                    containerColor = SurfaceWhite.copy(alpha = 0.96f),
                    tonalElevation = 2.dp,
                ) {
                    GanaDestination.entries.forEach { destination ->
                        val selected = currentRoute == destination.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = { navigateTo(destination) },
                            icon = {
                                Icon(
                                    imageVector = destination.icon,
                                    contentDescription = destination.label,
                                )
                            },
                            label = {
                                Text(
                                    text = destination.label,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = HelmetBlueDark,
                                selectedTextColor = HelmetBlue,
                                indicatorColor = HelmetBlueSoft,
                                unselectedIconColor = SlateMuted,
                                unselectedTextColor = SlateMuted,
                            ),
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = initialStartDestination,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(GanaDestination.HOME.route) {
                HomeScreen(
                    preferences = preferences,
                    activeConversationId = activeConversationId,
                    messages = activeMessages,
                    chatRepository = app.chatRepository,
                    assistantEngine = app.assistantEngine,
                    onConversationChanged = { activeConversationId = it },
                    onSetVoiceMuted = { muted ->
                        scope.launch {
                            app.preferencesRepository.setVoiceMuted(muted)
                            app.firestoreSync.syncVoiceSettings(preferences.copy(voiceMuted = muted))
                        }
                    },
                    onOpenSettings = { navigateTo(GanaDestination.SETTINGS) },
                    onCreateNewConversation = {
                        activeConversationId = null
                        scope.launch {
                            snackbarHostState.showSnackbar("Started a new conversation")
                        }
                    },
                )
            }
            composable(GanaDestination.HISTORY.route) {
                HistoryScreen(
                    conversations = conversations,
                    searchQuery = searchQuery,
                    onSearchQueryChange = { searchQuery = it },
                    onCreateConversation = {
                        scope.launch {
                            val title = "Conversation #${conversations.size + 1}"
                            val newId = app.chatRepository.createConversation(title)
                            activeConversationId = newId
                            navigateTo(GanaDestination.HOME)
                        }
                    },
                    onOpenConversation = { conversation ->
                        viewingConversationId = conversation.id
                        navController.navigate(MainActivity.ROUTE_CONVERSATION_DETAIL) {
                            launchSingleTop = true
                        }
                    },
                    onDeleteConversation = { id ->
                        scope.launch {
                            if (activeConversationId == id) activeConversationId = null
                            if (viewingConversationId == id) viewingConversationId = null
                            app.chatRepository.deleteConversation(id)
                        }
                    },
                    onClearAll = {
                        scope.launch {
                            // Clear in the cloud first: if that fails nothing local is deleted and
                            // the user is told, instead of history reappearing on the next launch.
                            val cleared = app.chatRepository.clearAll()
                            if (cleared.isSuccess) {
                                activeConversationId = null
                                viewingConversationId = null
                                snackbarHostState.showSnackbar("History cleared")
                            } else {
                                snackbarHostState.showSnackbar(
                                    "Couldn't clear cloud history. Check your connection and try again.",
                                )
                            }
                        }
                    },
                )
            }
            composable(MainActivity.ROUTE_CONVERSATION_DETAIL) {
                val selectedTitle = conversations.firstOrNull { it.id == viewingConversationId }?.title
                    ?: "Conversation"
                ConversationDetailScreen(
                    title = selectedTitle,
                    messages = viewingMessages,
                    onBack = { navController.popBackStack() },
                    onContinueInChat = {
                        activeConversationId = viewingConversationId
                        navController.popBackStack()
                        navigateTo(GanaDestination.HOME)
                    },
                )
            }
            composable(GanaDestination.FEATURES.route) {
                FeaturesScreen()
            }
            composable(GanaDestination.SETTINGS.route) {
                val spotifyState by app.spotifyManager.state.collectAsStateWithLifecycle()
                LaunchedEffect(Unit) {
                    app.spotifyManager.refreshAvailability()
                }
                val accountLabel = currentUser?.let { user ->
                    val name = user.displayName?.takeIf { it.isNotBlank() } ?: "Signed in"
                    "$name · ${user.email.orEmpty()}"
                } ?: "Not signed in · Local offline mode"

                SettingsScreen(
                    preferences = preferences,
                    updateUiState = updateUiState,
                    accountLabel = accountLabel,
                    onOpenAccount = {
                        val dest = if (currentUser != null) MainActivity.ROUTE_PROFILE else MainActivity.ROUTE_WELCOME
                        navController.navigate(dest) { launchSingleTop = true }
                    },
                    spotifyState = spotifyState,
                    onConnectSpotify = {
                        app.spotifyManager.connect { _, message ->
                            scope.launch { snackbarHostState.showSnackbar(message) }
                        }
                    },
                    onDisconnectSpotify = {
                        app.spotifyManager.disconnect()
                        scope.launch { snackbarHostState.showSnackbar("Disconnected from Spotify.") }
                    },
                    onSetVoiceMuted = { muted ->
                        scope.launch {
                            app.preferencesRepository.setVoiceMuted(muted)
                            app.firestoreSync.syncVoiceSettings(preferences.copy(voiceMuted = muted))
                        }
                    },
                    onSetAutoPlayVoice = { enabled ->
                        scope.launch {
                            app.preferencesRepository.setAutoPlayVoice(enabled)
                            app.firestoreSync.syncVoiceSettings(preferences.copy(autoPlayVoice = enabled))
                        }
                    },
                    onSetSpeechRate = { scope.launch { app.preferencesRepository.setVoiceSpeechRate(it) } },
                    onSetVoicePitch = { scope.launch { app.preferencesRepository.setVoicePitch(it) } },
                    onSetIdleAnimation = { scope.launch { app.preferencesRepository.setPipoIdleAnimationEnabled(it) } },
                    onSetFloatingSize = { scope.launch { app.preferencesRepository.setPipoFloatingSizeDp(it) } },
                    onSetSnapToEdge = { scope.launch { app.preferencesRepository.setPipoSnapToEdge(it) } },
                    onSetScreenUseText = { scope.launch { app.preferencesRepository.setScreenUseText(it) } },
                    onSetScreenUseScreenshot = { scope.launch { app.preferencesRepository.setScreenUseScreenshot(it) } },
                    onClearScreenContext = {
                        com.ganaai.app.screen.ScreenFrameBuffer.clear()
                        scope.launch { snackbarHostState.showSnackbar("Screen context cleared.") }
                    },
                    onStopScreenCapture = {
                        runCatching {
                            app.startService(com.ganaai.app.screen.ScreenCaptureService.stopIntent(app))
                        }
                        com.ganaai.app.screen.ScreenFrameBuffer.clear()
                        scope.launch { snackbarHostState.showSnackbar("Screen capture stopped.") }
                    },
                    onOpenPermissions = {
                        navController.navigate(MainActivity.ROUTE_PERMISSIONS) {
                            launchSingleTop = true
                        }
                    },
                    onCheckForUpdates = ::checkForUpdates,
                    onDownloadUpdate = ::downloadUpdate,
                    onCancelDownload = { downloadJob?.cancel() },
                    onInstallUpdate = ::installVerifiedUpdate,
                    onOpenInstallPermission = { app.updateManager.openInstallUnknownAppsSettings() },
                )
            }
            composable(MainActivity.ROUTE_WELCOME) {
                WelcomeScreen(
                    authManager = app.authManager,
                    firestoreSync = app.firestoreSync,
                    preferences = preferences,
                    onNavigateLogin = {
                        navController.navigate(MainActivity.ROUTE_LOGIN) { launchSingleTop = true }
                    },
                    onNavigateSignUp = {
                        navController.navigate(MainActivity.ROUTE_SIGNUP) { launchSingleTop = true }
                    },
                    onAuthSuccess = {
                        enterHomeAfterAuth("Signed in with Google")
                    },
                )
            }
            composable(MainActivity.ROUTE_LOGIN) {
                LoginScreen(
                    authManager = app.authManager,
                    firestoreSync = app.firestoreSync,
                    preferences = preferences,
                    onBack = { navController.popBackStack() },
                    onNavigateSignUp = {
                        navController.navigate(MainActivity.ROUTE_SIGNUP) { launchSingleTop = true }
                    },
                    onAuthSuccess = {
                        enterHomeAfterAuth("Signed in to Gana AI")
                    },
                )
            }
            composable(MainActivity.ROUTE_SIGNUP) {
                SignUpScreen(
                    authManager = app.authManager,
                    firestoreSync = app.firestoreSync,
                    preferences = preferences,
                    onBack = { navController.popBackStack() },
                    onNavigateLogin = {
                        navController.navigate(MainActivity.ROUTE_LOGIN) { launchSingleTop = true }
                    },
                    onAuthSuccess = {
                        enterHomeAfterAuth("Account created & synced")
                    },
                )
            }
            composable(MainActivity.ROUTE_PROFILE) {
                ProfileScreen(
                    user = currentUser,
                    authManager = app.authManager,
                    firestoreSync = app.firestoreSync,
                    onBack = { navController.popBackStack() },
                    onOpenWelcome = {
                        navController.navigate(MainActivity.ROUTE_WELCOME) { launchSingleTop = true }
                    },
                    onBeforeSignOut = { app.chatRepository.flushPendingSyncs() },
                    onSignedOut = {
                        activeConversationId = null
                        viewingConversationId = null
                        navController.navigate(MainActivity.ROUTE_WELCOME) {
                            popUpTo(0) { inclusive = true }
                            launchSingleTop = true
                        }
                        scope.launch { snackbarHostState.showSnackbar("Signed out") }
                    },
                )
            }
            composable(MainActivity.ROUTE_PERMISSIONS) {
                PermissionsScreen(
                    onBack = { navController.popBackStack() },
                )
            }
            composable(MainActivity.ROUTE_ASK_SCREEN) {
                val geminiClient = remember { GeminiClient() }
                AskAboutScreen(
                    geminiClient = geminiClient,
                    preferences = preferences,
                    chatRepository = app.chatRepository,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}
