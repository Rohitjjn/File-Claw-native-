package com.example

import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.ui.screens.AllFilesScreen
import com.example.ui.screens.EditorScreen
import com.example.ui.screens.FilePreviewScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.SearchScreen
import com.example.services.PlayerPlaybackService
import com.example.ui.player.EditorialEqualizerScreen
import com.example.ui.player.EditorialMusicPlayerScreen
import com.example.ui.video.EditorialVideoPlayerScreen
import com.example.ui.theme.FilesClawTheme
import com.example.viewmodel.MainViewModel
import com.example.viewmodel.PlayerViewModel
import com.example.viewmodel.VideoPlayerViewModel
import kotlinx.coroutines.flow.first

class MainActivity : ComponentActivity() {

    private companion object {
        const val STATE_SKIP_GATE = "skip_permission_gate"
        const val STATE_ACTIVE_AUDIO_PATH = "active_audio_track_path"
        const val STATE_ACTIVE_VIDEO_PATH = "active_video_path"
    }

    private val _permissionCheckState = mutableStateOf(false)

    /** Same instance Compose gets from viewModel(): both are scoped to this Activity. */
    private val mainViewModel: MainViewModel by viewModels()
    private val playerViewModel: PlayerViewModel by viewModels()
    private val videoPlayerViewModel: VideoPlayerViewModel by viewModels()
    private val activePlayerTrackPath = mutableStateOf<String?>(null)
    private val activeVideoPath = mutableStateOf<String?>(null)
    @Volatile private var isVideoRouteActive: Boolean = false
    private var videoPipReceiverRegistered: Boolean = false

    private val videoPipReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: android.content.Intent?) {
            when (intent?.action) {
                com.example.core.video.VideoPipActionPolicy.ACTION_PREV -> videoPlayerViewModel.previousVideo()
                com.example.core.video.VideoPipActionPolicy.ACTION_PLAY_PAUSE -> videoPlayerViewModel.togglePlayPause()
                com.example.core.video.VideoPipActionPolicy.ACTION_NEXT -> videoPlayerViewModel.nextVideo()
            }
        }
    }

    /**
     * Shortcut intents to act on. Deliberately Compose state that starts null on every (re)creation:
     * the old code keyed a LaunchedEffect on Activity.getIntent(), which is not state, so a rotation
     * re-ran it and re-imported the same file / re-opened the last file each time.
     */
    private val pendingShortcutIntent = mutableStateOf<android.content.Intent?>(null)

    /** True once the user opened a file from another app or chose to continue without all-files access. */
    private val skipPermissionGate = mutableStateOf(false)

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_SKIP_GATE, skipPermissionGate.value)
        (playerViewModel.uiState.value.currentTrack?.path ?: activePlayerTrackPath.value)?.let {
            outState.putString(STATE_ACTIVE_AUDIO_PATH, it)
        }
        (videoPlayerViewModel.uiState.value.currentItem?.path ?: activeVideoPath.value)?.let {
            outState.putString(STATE_ACTIVE_VIDEO_PATH, it)
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    /** Runs exactly once per delivered intent (never on configuration changes). */
    private fun handleIncomingIntent(actIntent: android.content.Intent) {
        if (actIntent.action == android.content.Intent.ACTION_VIEW) {
            actIntent.data?.let { uri ->
                // Opening a content:// document needs no broad storage permission at all.
                skipPermissionGate.value = true
                mainViewModel.closeFileManagerViewer()
                mainViewModel.importFileFromUri(uri)
            }
        } else {
            pendingShortcutIntent.value = actIntent
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        _permissionCheckState.value = hasRequiredPermissions(this)
        skipPermissionGate.value = savedInstanceState?.getBoolean(STATE_SKIP_GATE, false) == true
        activePlayerTrackPath.value = savedInstanceState?.getString(STATE_ACTIVE_AUDIO_PATH)
        activeVideoPath.value = savedInstanceState?.getString(STATE_ACTIVE_VIDEO_PATH)
        if (savedInstanceState == null) handleIncomingIntent(intent)

        val pipFilter = android.content.IntentFilter().apply {
            addAction(com.example.core.video.VideoPipActionPolicy.ACTION_PREV)
            addAction(com.example.core.video.VideoPipActionPolicy.ACTION_PLAY_PAUSE)
            addAction(com.example.core.video.VideoPipActionPolicy.ACTION_NEXT)
        }
        androidx.core.content.ContextCompat.registerReceiver(
            this,
            videoPipReceiver,
            pipFilter,
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
        )
        videoPipReceiverRegistered = true

        val requestPermissionLauncher = registerForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
        ) { _ ->
            _permissionCheckState.value = hasRequiredPermissions(this)
        }

        val permissionManager = com.example.domain.filemanager.StoragePermissionManager(this)

        val requestStandardPermissions = {
            requestPermissionLauncher.launch(permissionManager.getFallbackOrLegacyPermissions())
        }

        val requestManageAllFilesPermission = {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                try {
                    permissionManager.buildAllFilesAccessIntent()?.let { startActivity(it) }
                } catch (e: Exception) {
                    Log.w("MainActivity", "Failed to launch All Files Access settings", e)
                }
            }
        }

        enableEdgeToEdge()
        setContent {
            val settings by mainViewModel.settingsState.collectAsState()
            val fileEvent by mainViewModel.fileEvent.collectAsState()
            val hasPermissions = _permissionCheckState.value || skipPermissionGate.value

            // Display dynamic notifications (e.g. Save completed, Import files complete)
            LaunchedEffect(fileEvent) {
                fileEvent?.let { message ->
                    Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
                    mainViewModel.clearFileEvent()
                }
            }

            FilesClawTheme(themeSetting = settings.theme) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxSize()
                ) {
                if (!hasPermissions) {
                    val isManageAllFilesRequired = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R
                    PermissionGateScreen(
                        onRequestPermissions = requestStandardPermissions,
                        onRequestAllFilesAccess = requestManageAllFilesPermission,
                        isManageAllFilesRequired = isManageAllFilesRequired,
                        onContinueWithoutAccess = { skipPermissionGate.value = true }
                    )
                } else {
                    val navController = rememberNavController()

                    // Dynamic Shortcuts Registration
                    LaunchedEffect(Unit) {
                        try {
                            val shortcutLastOpened = androidx.core.content.pm.ShortcutInfoCompat.Builder(this@MainActivity, "shortcut_last_opened")
                                .setShortLabel("Last Opened File")
                                .setLongLabel("Open the last opened file")
                                .setIcon(androidx.core.graphics.drawable.IconCompat.createWithResource(this@MainActivity, R.drawable.ic_shortcut_last_opened))
                                .setIntent(
                                    android.content.Intent(this@MainActivity, MainActivity::class.java).apply {
                                        action = "com.example.action.LAST_OPENED"
                                        flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
                                    }
                                )
                                .build()

                            val shortcutHistory = androidx.core.content.pm.ShortcutInfoCompat.Builder(this@MainActivity, "shortcut_history")
                                .setShortLabel("History")
                                .setLongLabel("View recent files history")
                                .setIcon(androidx.core.graphics.drawable.IconCompat.createWithResource(this@MainActivity, R.drawable.ic_shortcut_history))
                                .setIntent(
                                    android.content.Intent(this@MainActivity, MainActivity::class.java).apply {
                                        action = "com.example.action.HISTORY"
                                        flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
                                    }
                                )
                                .build()

                            val shortcutSettings = androidx.core.content.pm.ShortcutInfoCompat.Builder(this@MainActivity, "shortcut_settings")
                                .setShortLabel("Settings")
                                .setLongLabel("Open app settings")
                                .setIcon(androidx.core.graphics.drawable.IconCompat.createWithResource(this@MainActivity, R.drawable.ic_shortcut_settings))
                                .setIntent(
                                    android.content.Intent(this@MainActivity, MainActivity::class.java).apply {
                                        action = "com.example.action.SETTINGS"
                                        flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
                                    }
                                )
                                .build()

                            androidx.core.content.pm.ShortcutManagerCompat.setDynamicShortcuts(
                                this@MainActivity,
                                listOf(shortcutLastOpened, shortcutHistory, shortcutSettings)
                            )
                        } catch (e: Exception) {
                            Log.w("MainActivity", "Failed to register dynamic shortcuts", e)
                        }
                    }

                    // Handle App Shortcuts & Archive Notification Deep-Link Intents
                    LaunchedEffect(pendingShortcutIntent.value) {
                        pendingShortcutIntent.value?.let { actIntent ->
                            val openPlayerFromNotification = actIntent.getBooleanExtra(
                                PlayerPlaybackService.EXTRA_OPEN_PLAYER,
                                false
                            )
                            if (openPlayerFromNotification) {
                                val currentRoute = navController.currentBackStackEntry?.destination?.route
                                if (currentRoute != "player") {
                                    navController.navigate("player") {
                                        launchSingleTop = true
                                    }
                                }
                                pendingShortcutIntent.value = null
                                return@LaunchedEffect
                            }

                            val openModal = actIntent.getBooleanExtra(
                                com.example.data.filemanager.FileTransferWorker.EXTRA_OPEN_ARCHIVE_MODAL,
                                false
                            )
                            val openFolderPath = actIntent.getStringExtra(
                                com.example.data.filemanager.FileTransferWorker.EXTRA_OPEN_FOLDER_PATH
                            )?.takeIf { it.isNotBlank() }

                            if (openModal || openFolderPath != null) {
                                if (openModal) {
                                    mainViewModel.requestFileManagerArchiveModal()
                                }
                                if (openFolderPath != null) {
                                    mainViewModel.openFileManagerFolderFromNotification(openFolderPath)
                                }
                                val currentRoute = navController.currentBackStackEntry?.destination?.route
                                if (currentRoute != null && currentRoute != "splash" && currentRoute != "home") {
                                    navController.navigate("home") {
                                        popUpTo("home") { inclusive = false }
                                        launchSingleTop = true
                                    }
                                }
                                pendingShortcutIntent.value = null
                                return@LaunchedEffect
                            }

                            val action = actIntent.action
                            if (action == "com.example.action.LAST_OPENED") {
                                try {
                                    val lastFile = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        val db = com.example.data.AppDatabase.getDatabase(applicationContext)
                                        db.recentFileDao().getAllRecentFiles().first().firstOrNull()
                                    }
                                    if (lastFile != null) {
                                        if (com.example.core.audio.AudioFilePolicy.isAudioEntity(lastFile)) {
                                            activePlayerTrackPath.value = lastFile.path
                                            playerViewModel.openTrack(lastFile.path)
                                            activePlayerTrackPath.value = null
                                            navController.navigate("player") {
                                                launchSingleTop = true
                                            }
                                        } else if (lastFile.extension.lowercase(java.util.Locale.US) in com.example.core.video.VideoQueueRepository.VIDEO_EXTENSIONS) {
                                            videoPlayerViewModel.openVideo(lastFile.path)
                                            navController.navigate("editorial_video_player") {
                                                launchSingleTop = true
                                            }
                                        } else {
                                            mainViewModel.closeFileManagerViewer()
                                            mainViewModel.openFile(lastFile)
                                            if (lastFile.extension.lowercase() == "txt" && settings.defaultToEditOnOpen) {
                                                navController.navigate("editor") {
                                                    launchSingleTop = true
                                                }
                                            } else {
                                                navController.navigate("preview") {
                                                    launchSingleTop = true
                                                }
                                            }
                                        }
                                    } else {
                                        Toast.makeText(applicationContext, "No history found", Toast.LENGTH_SHORT).show()
                                    }
                                } catch (e: Exception) {
                                    Log.w("MainActivity", "Failed to handle LAST_OPENED shortcut", e)
                                }
                            } else if (action == "com.example.action.HISTORY") {
                                navController.navigate("home") {
                                    popUpTo("splash") { inclusive = true }
                                }
                            } else if (action == "com.example.action.SETTINGS") {
                                navController.navigate("settings") {
                                    launchSingleTop = true
                                }
                            }
                        }
                    }
                    
                    // Persist current destination route so Recents/process recreation resumes the active screen
                    DisposableEffect(navController) {
                        val listener = androidx.navigation.NavController.OnDestinationChangedListener { _, destination, _ ->
                            isVideoRouteActive = destination.route == "editorial_video_player"
                            destination.route?.let { route ->
                                mainViewModel.saveLastAppRoute(route)
                            }
                        }
                        navController.addOnDestinationChangedListener(listener)
                        onDispose {
                            navController.removeOnDestinationChangedListener(listener)
                        }
                    }

                    val navigateToPreviewWithEditOnOpen = {
                        val fileState = mainViewModel.currentFileState.value
                        val currentRoute = navController.currentBackStackEntry?.destination?.route
                        if (currentRoute != "preview" && currentRoute != "editor") {
                            if (fileState.opensInEditor() && settings.defaultToEditOnOpen) {
                                navController.navigate("editor") {
                                    launchSingleTop = true
                                }
                            } else {
                                navController.navigate("preview") {
                                    launchSingleTop = true
                                }
                            }
                        }
                    }

                    // Collect navigation events via one-shot channel flow
                    LaunchedEffect(mainViewModel) {
                        mainViewModel.navigationEvent.collect { event ->
                            when (event) {
                                is MainViewModel.NavigationEvent.NavigateToPreview -> {
                                    if (!mainViewModel.fileManagerViewerOpen.value) {
                                        val currentRoute = navController.currentBackStackEntry?.destination?.route
                                        if (currentRoute != "preview" && currentRoute != "editor") {
                                            if (event.fileState.opensInEditor() && settings.defaultToEditOnOpen) {
                                                navController.navigate("editor") {
                                                    launchSingleTop = true
                                                }
                                            } else {
                                                navController.navigate("preview") {
                                                    launchSingleTop = true
                                                }
                                            }
                                        } else if (currentRoute == "preview" && event.fileState.opensInEditor() && settings.defaultToEditOnOpen) {
                                            navController.navigate("editor") {
                                                popUpTo("preview") { inclusive = true }
                                                launchSingleTop = true
                                            }
                                        }
                                    }
                                }
                                is MainViewModel.NavigationEvent.NavigateToPlayer -> {
                                    activePlayerTrackPath.value = event.trackPath
                                    playerViewModel.openTrack(event.trackPath)
                                    activePlayerTrackPath.value = null
                                    val currentRoute = navController.currentBackStackEntry?.destination?.route
                                    if (currentRoute != "player") {
                                        navController.navigate("player") {
                                            launchSingleTop = true
                                        }
                                    }
                                }
                                is MainViewModel.NavigationEvent.NavigateToVideoPlayer -> {
                                    activeVideoPath.value = event.videoPath
                                    videoPlayerViewModel.openVideo(event.videoPath)
                                    val currentRoute = navController.currentBackStackEntry?.destination?.route
                                    if (currentRoute != "editorial_video_player") {
                                        navController.navigate("editorial_video_player") {
                                            launchSingleTop = true
                                        }
                                    }
                                }
                                is MainViewModel.NavigationEvent.ShowError -> {
                                    Toast.makeText(this@MainActivity, event.message, Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = "splash",
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background),
                        enterTransition = {
                            fadeIn(animationSpec = tween(160, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                        },
                        exitTransition = {
                            fadeOut(animationSpec = tween(140, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                        },
                        popEnterTransition = {
                            fadeIn(animationSpec = tween(160, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                        },
                        popExitTransition = {
                            fadeOut(animationSpec = tween(140, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                        }
                    ) {
                        composable("splash") {
                            SplashScreen(
                                onNavigateToHome = {
                                    val isArchiveDeepLink = intent?.getBooleanExtra(
                                        com.example.data.filemanager.FileTransferWorker.EXTRA_OPEN_ARCHIVE_MODAL,
                                        false
                                    ) == true || !intent?.getStringExtra(
                                        com.example.data.filemanager.FileTransferWorker.EXTRA_OPEN_FOLDER_PATH
                                    ).isNullOrBlank()
                                    val hasExternalAction = intent?.action == android.content.Intent.ACTION_VIEW ||
                                        pendingShortcutIntent.value?.action in setOf(
                                            "com.example.action.LAST_OPENED",
                                            "com.example.action.HISTORY",
                                            "com.example.action.SETTINGS"
                                        )
                                    val restoreRoute = when {
                                        isArchiveDeepLink -> "home"
                                        hasExternalAction -> {
                                            mainViewModel.closeFileManagerViewer()
                                            "home"
                                        }
                                        mainViewModel.fileManagerViewerOpen.value -> "home"
                                        else -> mainViewModel.getLastRestorableAppRoute()
                                    }
                                    navController.navigate("home") {
                                        popUpTo("splash") { inclusive = true }
                                    }
                                    when (restoreRoute) {
                                        "preview", "editor" -> {
                                            mainViewModel.restoreLastPreviewedFileIfNeeded()
                                            navController.navigate(restoreRoute) {
                                                launchSingleTop = true
                                            }
                                        }
                                        "all_files", "search", "settings" -> {
                                            navController.navigate(restoreRoute) {
                                                launchSingleTop = true
                                            }
                                        }
                                    }
                                }
                            )
                        }

                        composable("home") {
                            HomeScreen(
                                viewModel = mainViewModel,
                                onNavigateToPreview = navigateToPreviewWithEditOnOpen,
                                onNavigateToSettings = {
                                    navController.navigate("settings")
                                },
                                onNavigateToAllFiles = {
                                    navController.navigate("all_files")
                                },
                                onNavigateToSearch = {
                                    navController.navigate("search")
                                }
                            )
                        }

                        composable("all_files") {
                            AllFilesScreen(
                                viewModel = mainViewModel,
                                onBackClick = {
                                    navController.popBackStack()
                                },
                                onNavigateToPreview = navigateToPreviewWithEditOnOpen
                            )
                        }

                        composable("search") {
                            SearchScreen(
                                viewModel = mainViewModel,
                                onBackClick = {
                                    mainViewModel.updateSearchQuery("")
                                    navController.popBackStack()
                                }
                            )
                        }

                        composable("preview") {
                            FilePreviewScreen(
                                viewModel = mainViewModel,
                                onBackClick = {
                                    if (!navController.popBackStack()) {
                                        navController.navigate("home") {
                                            popUpTo(navController.graph.id) { inclusive = true }
                                            launchSingleTop = true
                                        }
                                    }
                                }
                            )
                        }

                        composable("editor") {
                            EditorScreen(
                                viewModel = mainViewModel,
                                onBackClick = {
                                    navController.popBackStack()
                                }
                            )
                        }

                        composable("player") {
                            val isDark = when (settings.theme) {
                                "Dark" -> true
                                "Light" -> false
                                else -> androidx.compose.foundation.isSystemInDarkTheme()
                            }
                            EditorialMusicPlayerScreen(
                                playerViewModel = playerViewModel,
                                initialTrackPath = activePlayerTrackPath.value,
                                isDarkTheme = isDark,
                                onBackClick = {
                                    playerViewModel.onPlayerScreenExit()
                                    if (!navController.popBackStack()) {
                                        navController.navigate("home") {
                                            popUpTo(navController.graph.id) { inclusive = true }
                                            launchSingleTop = true
                                        }
                                    }
                                },
                                onOpenEqualizer = {
                                    navController.navigate("equalizer") {
                                        launchSingleTop = true
                                    }
                                }
                            )
                        }

                        composable("editorial_video_player") {
                            EditorialVideoPlayerScreen(
                                videoPlayerViewModel = videoPlayerViewModel,
                                initialVideoPath = activeVideoPath.value,
                                onBackClick = {
                                    playerViewModel.reattachEqualizerToAudioPlayer()
                                    if (!navController.popBackStack()) {
                                        navController.navigate("home") {
                                            popUpTo(navController.graph.id) { inclusive = true }
                                            launchSingleTop = true
                                        }
                                    }
                                },
                                onOpenEqualizer = {
                                    navController.navigate("equalizer?src=video") {
                                        launchSingleTop = true
                                    }
                                }
                            )
                        }

                        composable(
                            route = "equalizer?src={src}",
                            arguments = listOf(
                                androidx.navigation.navArgument("src") {
                                    type = androidx.navigation.NavType.StringType
                                    nullable = true
                                    defaultValue = null
                                }
                            )
                        ) { backStackEntry ->
                            val src = backStackEntry.arguments?.getString("src")
                            val isDark = src == "video" || when (settings.theme) {
                                "Dark" -> true
                                "Light" -> false
                                else -> androidx.compose.foundation.isSystemInDarkTheme()
                            }
                            EditorialEqualizerScreen(
                                playerViewModel = playerViewModel,
                                isDarkTheme = isDark,
                                onBackClick = {
                                    navController.popBackStack()
                                }
                            )
                        }

                        composable("settings") {
                            SettingsScreen(
                                viewModel = mainViewModel,
                                onBackClick = {
                                    navController.popBackStack()
                                }
                            )
                        }
                    }
                }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        _permissionCheckState.value = hasRequiredPermissions(this)
        // Intentionally do NOT auto-navigate to editorial_video_player when relaunching after PiP close.
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val state = videoPlayerViewModel.uiState.value
        val shouldPip = com.example.core.video.VideoPipPolicy.decideAutoPip(
            isPlaying = state.isPlaying,
            enabled = state.isAutoPipEnabled,
            routeActive = isVideoRouteActive,
            hasError = state.errorMessage != null,
            isBufferingOnly = state.isBuffering && !state.isPlaying
        )
        if (shouldPip) {
            com.example.core.video.VideoPipController.enter(
                activity = this,
                aspectRatio = state.aspectRatio,
                isPlaying = state.isPlaying,
                hasPrev = state.hasPrev,
                hasNext = state.hasNext,
                queueEmpty = state.queue.isEmpty()
            )
        }
    }

    override fun onStop() {
        super.onStop()
        playerViewModel.onAppHidden(isChangingConfigurations)
    }

    override fun onDestroy() {
        if (videoPipReceiverRegistered) {
            runCatching { unregisterReceiver(videoPipReceiver) }
            videoPipReceiverRegistered = false
        }
        super.onDestroy()
    }

    private fun hasRequiredPermissions(context: android.content.Context): Boolean {
        return com.example.domain.filemanager.StoragePermissionManager(context).hasAnyStorageAccess()
    }
}

@Composable
fun PermissionGateScreen(
    onRequestPermissions: () -> Unit,
    onRequestAllFilesAccess: () -> Unit,
    isManageAllFilesRequired: Boolean,
    onContinueWithoutAccess: () -> Unit = {}
) {
    com.example.ui.theme.GlassBackdrop {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(
                    state = rememberScrollState(),
                )
        ) {
            Icon(
                imageVector = Icons.Outlined.FolderCopy,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(80.dp)
            )
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = "Storage Access Required",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "To search, preview, and edit files on your device safely, File Claw requires storage access permissions.",
                fontSize = 14.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            TextButton(onClick = onContinueWithoutAccess) {
                Text("Continue without full access")
            }
            Spacer(modifier = Modifier.height(24.dp))

            if (!isManageAllFilesRequired) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("Standard Storage Access", fontWeight = FontWeight.Bold)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "Required to read and scan documents, images, and audio across standard directory indices.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = onRequestPermissions,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("grant_permission_btn")
                        ) {
                            Text("Grant Permission")
                        }
                    }
                }
            } else {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("Manage All Files Access", fontWeight = FontWeight.Bold)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "Allowing 'All Files Access' ensures File Claw can scan search indices, parse subfolders, and edit documents safely.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = onRequestAllFilesAccess,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("grant_manage_storage_btn")
                        ) {
                            Text("Enable in Settings")
                        }
                    }
                }
            }
        }
    }
    }
}

/** Only fully loaded, writable text files go straight into the editor; truncated or converted views stay read-only. */
private fun MainViewModel.FileContentState.opensInEditor(): Boolean =
    this is MainViewModel.FileContentState.TextSuccess && this.editable
