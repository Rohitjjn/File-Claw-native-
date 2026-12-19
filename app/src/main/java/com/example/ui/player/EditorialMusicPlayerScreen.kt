package com.example.ui.player

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.core.audio.AudioActionHelper
import com.example.core.audio.AudioArtworkLoader
import com.example.core.audio.AudioFilePolicy
import com.example.core.audio.AudioTrack
import com.example.core.audio.BackgroundPlaybackPolicy
import com.example.core.audio.RepeatMode
import com.example.viewmodel.PlayerViewModel
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private enum class ActivePlayerOverlay {
    NONE,
    PLAYLIST,
    PLAYER_MENU,
    SONG_MENU,
    SLEEP_TIMER,
    PROPERTIES
}

/**
 * Native Compose replication of the "Sonata — Claude Warm Editorial" music player.
 * Single non-scrollable screen supporting Light & Dark palettes, parent-folder queue,
 * bounded embedded artwork with vinyl fallback, seek scrubbing, and audio actions.
 */
@Composable
fun EditorialMusicPlayerScreen(
    playerViewModel: PlayerViewModel,
    initialTrackPath: String?,
    isDarkTheme: Boolean = isSystemInDarkTheme(),
    onBackClick: () -> Unit,
    onOpenEqualizer: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by playerViewModel.uiState.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val editorialColors = if (isDarkTheme) DarkEditorialPlayerColors else LightEditorialPlayerColors
    var showBgNotificationDialog by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        showBgNotificationDialog = false
        playerViewModel.setBackgroundPlayEnabled(
            enabled = true,
            notificationBlocked = !granted
        )
    }

    LaunchedEffect(initialTrackPath) {
        if (!initialTrackPath.isNullOrBlank()) {
            playerViewModel.openTrack(initialTrackPath)
        }
    }

    // Re-check WRITE_SETTINGS permission when returning from system Settings.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                playerViewModel.retryPendingRingtoneIfPermitted()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var activeOverlay by remember { mutableStateOf(ActivePlayerOverlay.NONE) }
    var selectedSongForMenu by remember { mutableStateOf<AudioTrack?>(null) }
    var propertiesTrack by remember { mutableStateOf<AudioTrack?>(null) }
    var currentArtwork by remember(state.currentTrack?.artworkCacheKey) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(state.currentTrack?.artworkCacheKey) {
        val track = state.currentTrack
        currentArtwork = if (track != null) AudioArtworkLoader.loadArtwork(track) else null
    }

    // Auto-dismiss transient toast banner after ~2.2 seconds.
    LaunchedEffect(state.toastId, state.toastMessage) {
        val msg = state.toastMessage ?: return@LaunchedEffect
        val shownId = state.toastId
        if (msg.isNotEmpty()) {
            delay(2_200L)
            playerViewModel.consumeToast(shownId)
        }
    }

    val closeOverlays = {
        activeOverlay = ActivePlayerOverlay.NONE
        selectedSongForMenu = null
    }

    BackHandler(enabled = activeOverlay != ActivePlayerOverlay.NONE || state.pendingRingtoneTrack != null) {
        when {
            state.pendingRingtoneTrack != null -> playerViewModel.dismissRingtonePermissionDialog()
            activeOverlay == ActivePlayerOverlay.SONG_MENU -> {
                selectedSongForMenu = null
                activeOverlay = ActivePlayerOverlay.PLAYLIST
            }
            else -> closeOverlays()
        }
    }

    val currentTrack = state.currentTrack
    val variant = remember(currentTrack?.id) {
        AudioFilePolicy.variantForTrack(currentTrack?.id ?: "default")
    }
    val hasOverlayOpen = activeOverlay != ActivePlayerOverlay.NONE

    CompositionLocalProvider(LocalEditorialColors provides editorialColors) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .fillMaxSize()
                .editorialPaperTexture(editorialColors.paper, editorialColors.dotGrid)
                .testTag("editorial_player_screen")
        ) {
            // Centered non-scrollable single-screen shell (max width 440.dp)
            Column(
                verticalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 440.dp)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                // 1. Header bar: Back circle left | Playlist + 3-dot circles right
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    EditorialCircleIconButton(
                        onClick = {
                            if (hasOverlayOpen) closeOverlays() else onBackClick()
                        },
                        contentDescription = "Go Back",
                        testTag = "player_back"
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ChevronLeft,
                            contentDescription = null,
                            tint = editorialColors.ink,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        EditorialCircleIconButton(
                            onClick = { activeOverlay = ActivePlayerOverlay.PLAYLIST },
                            contentDescription = "Open Playlist",
                            testTag = "player_playlist_open"
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.PlaylistPlay,
                                contentDescription = null,
                                tint = editorialColors.ink,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        EditorialCircleIconButton(
                            onClick = {
                                if (currentTrack != null) {
                                    activeOverlay = ActivePlayerOverlay.PLAYER_MENU
                                }
                            },
                            contentDescription = "Track Options",
                            testTag = "player_menu_open"
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MoreVert,
                                contentDescription = null,
                                tint = editorialColors.ink,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // 2. Main centered editorial player card
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = editorialColors.elevated,
                    border = BorderStroke(1.dp, editorialColors.hairline),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(vertical = 14.dp)
                ) {
                    Column(
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 22.dp, vertical = 22.dp)
                    ) {
                        // Artwork / Loading / Error area
                        BoxWithConstraints(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        ) {
                            val artMaxSize = minOf(maxWidth, maxHeight, 290.dp).coerceAtLeast(120.dp)
                            when {
                                state.isLoadingQueue && currentTrack == null -> {
                                    CircularProgressIndicator(
                                        color = editorialColors.terracotta,
                                        strokeWidth = 2.5.dp,
                                        modifier = Modifier.size(36.dp)
                                    )
                                }
                                state.queue.errorMessage != null -> {
                                    PlayerErrorCard(
                                        message = state.queue.errorMessage.orEmpty(),
                                        canSkip = state.queue.tracks.size > 1,
                                        onRetry = { playerViewModel.retryCurrentTrack() },
                                        onSkip = { playerViewModel.skipFromError() }
                                    )
                                }
                                else -> {
                                    EditorialArtworkFrame(
                                        variant = variant,
                                        editionText = AudioFilePolicy.editionLabel(state.queue.currentIndex),
                                        artworkBitmap = currentArtwork,
                                        isPlaying = state.queue.isPlaying,
                                        contentDescription = currentTrack?.title ?: "Audio artwork",
                                        modifier = Modifier.size(artMaxSize)
                                    )
                                }
                            }
                        }

                        // Title & Artist
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 18.dp, bottom = 14.dp, start = 4.dp, end = 4.dp)
                        ) {
                            Text(
                                text = currentTrack?.title ?: "No Tracks Available",
                                fontFamily = EditorialFonts.Serif,
                                fontWeight = FontWeight.Medium,
                                fontSize = 25.sp,
                                lineHeight = 30.sp,
                                letterSpacing = (-0.3).sp,
                                color = editorialColors.ink,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = currentTrack?.artist ?: "Playlist is empty",
                                fontFamily = EditorialFonts.Sans,
                                fontWeight = FontWeight.Normal,
                                fontSize = 13.5.sp,
                                color = editorialColors.secondary,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        // Progress line & tabular monospace timestamps
                        EditorialSeekBar(
                            positionMs = state.displayedPositionMs,
                            durationMs = state.displayedDurationMs,
                            isDragging = state.isScrubbing,
                            enabled = currentTrack != null && state.displayedDurationMs > 0L,
                            onScrubStart = { playerViewModel.startScrubbing(it) },
                            onScrubChange = { playerViewModel.updateScrubPosition(it) },
                            onScrubEnd = { playerViewModel.finishScrubbing(it) },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        // Exact 5-button transport row: Shuffle | Prev | Play/Pause 62dp | Next | Repeat
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                        ) {
                            // 1. Shuffle (40.dp visual inside 48.dp touch target)
                            EditorialControlButton(
                                active = state.queue.shuffle,
                                visualSizeDp = 40,
                                onClick = { playerViewModel.toggleShuffle() },
                                contentDescription = if (state.queue.shuffle) "Shuffle on" else "Shuffle off",
                                testTag = "player_shuffle"
                            ) { tint ->
                                Icon(
                                    imageVector = Icons.Outlined.Shuffle,
                                    contentDescription = null,
                                    tint = tint,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            // 2. Previous (44.dp visual inside 48.dp touch target)
                            EditorialControlButton(
                                active = false,
                                visualSizeDp = 44,
                                onClick = { playerViewModel.previousTrack() },
                                contentDescription = "Previous",
                                testTag = "player_prev"
                            ) { tint ->
                                Icon(
                                    imageVector = Icons.Outlined.SkipPrevious,
                                    contentDescription = null,
                                    tint = tint,
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            // 3. Play / Pause primary circular button (62.dp terracotta)
                            Surface(
                                onClick = { playerViewModel.togglePlayPause() },
                                shape = CircleShape,
                                color = editorialColors.terracotta,
                                shadowElevation = 8.dp,
                                modifier = Modifier
                                    .size(62.dp)
                                    .shadow(
                                        elevation = 10.dp,
                                        shape = CircleShape,
                                        ambientColor = editorialColors.terracottaGlow,
                                        spotColor = editorialColors.terracottaGlow
                                    )
                                    .semantics {
                                        contentDescription = if (state.queue.isPlaying) "Pause" else "Play"
                                    }
                                    .testTag("player_play_pause")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (state.queue.isPlaying) {
                                            Icons.Outlined.Pause
                                        } else {
                                            Icons.Outlined.PlayArrow
                                        },
                                        contentDescription = null,
                                        tint = editorialColors.onAccent,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }

                            // 4. Next (44.dp visual inside 48.dp touch target)
                            EditorialControlButton(
                                active = false,
                                visualSizeDp = 44,
                                onClick = { playerViewModel.nextTrack() },
                                contentDescription = "Next",
                                testTag = "player_next"
                            ) { tint ->
                                Icon(
                                    imageVector = Icons.Outlined.SkipNext,
                                    contentDescription = null,
                                    tint = tint,
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            // 5. Repeat (40.dp visual inside 48.dp touch target + "1" badge when ONE)
                            Box(contentAlignment = Alignment.Center) {
                                EditorialControlButton(
                                    active = state.queue.repeat != RepeatMode.OFF,
                                    visualSizeDp = 40,
                                    onClick = { playerViewModel.cycleRepeat() },
                                    contentDescription = state.queue.repeat.toastLabel,
                                    testTag = "player_repeat"
                                ) { tint ->
                                    Icon(
                                        imageVector = Icons.Outlined.Repeat,
                                        contentDescription = null,
                                        tint = tint,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                if (state.queue.repeat == RepeatMode.ONE) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(top = 5.dp, end = 5.dp)
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(editorialColors.terracotta)
                                    ) {
                                        Text(
                                            text = "1",
                                            fontFamily = EditorialFonts.Mono,
                                            fontSize = 8.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = Color.White,
                                            lineHeight = 9.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Shared overlay backdrop
            EditorialBackdrop(
                visible = hasOverlayOpen,
                onDismiss = closeOverlays
            )

            // Bottom Sheet 1: Playlist drawer
            PlaylistBottomSheet(
                visible = activeOverlay == ActivePlayerOverlay.PLAYLIST ||
                    activeOverlay == ActivePlayerOverlay.SONG_MENU,
                tracks = state.queue.tracks,
                folderName = state.queue.folderName,
                currentIndex = state.queue.currentIndex,
                isPlaying = state.queue.isPlaying,
                upNextQueue = state.queue.upNextQueue,
                onSelectTrack = { idx ->
                    playerViewModel.playTrackAtIndex(idx)
                },
                onOpenSongMenu = { track ->
                    selectedSongForMenu = track
                    activeOverlay = ActivePlayerOverlay.SONG_MENU
                },
                onClose = closeOverlays
            )

            // Bottom Sheet 2: Player screen 3-dot menu (Round 20: includes Equalizer & Background play)
            PlayerMenuBottomSheet(
                visible = activeOverlay == ActivePlayerOverlay.PLAYER_MENU,
                track = currentTrack,
                trackIndex = state.queue.currentIndex,
                sleepStatusLabel = state.sleepStatusLabel,
                backgroundPlayEnabled = state.backgroundPlayEnabled,
                onShare = {
                    currentTrack?.let { playerViewModel.shareTrack(it) }
                    closeOverlays()
                },
                onSetRingtone = {
                    currentTrack?.let { playerViewModel.requestSetAsRingtone(it) }
                    closeOverlays()
                },
                onOpenSleepTimer = {
                    activeOverlay = ActivePlayerOverlay.SLEEP_TIMER
                },
                onOpenEqualizer = {
                    closeOverlays()
                    onOpenEqualizer()
                },
                onToggleBackgroundPlay = { enabled ->
                    if (!enabled) {
                        playerViewModel.setBackgroundPlayEnabled(false)
                    } else {
                        val hasNotifPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) == PackageManager.PERMISSION_GRANTED
                        val needsPrompt = BackgroundPlaybackPolicy.notificationNeeded(
                            backgroundPlayEnabled = true,
                            sdkInt = Build.VERSION.SDK_INT,
                            hasPostNotificationsPermission = hasNotifPermission
                        )
                        if (needsPrompt) {
                            closeOverlays()
                            showBgNotificationDialog = true
                        } else {
                            playerViewModel.setBackgroundPlayEnabled(true, notificationBlocked = false)
                        }
                    }
                },
                onOpenProperties = {
                    currentTrack?.let {
                        propertiesTrack = it
                        playerViewModel.enrichTrackForProperties(it)
                        activeOverlay = ActivePlayerOverlay.PROPERTIES
                    }
                },
                onMoveToTrash = {
                    currentTrack?.let { playerViewModel.moveTrackToTrash(it) }
                    closeOverlays()
                }
            )

            // Bottom Sheet 3: Individual song 3-dot menu (layered over Playlist)
            SongItemMenuBottomSheet(
                visible = activeOverlay == ActivePlayerOverlay.SONG_MENU,
                track = selectedSongForMenu,
                onPlayNext = {
                    selectedSongForMenu?.let { playerViewModel.playNextInQueue(it.id) }
                    selectedSongForMenu = null
                    activeOverlay = ActivePlayerOverlay.PLAYLIST
                },
                onAddToQueue = {
                    selectedSongForMenu?.let { playerViewModel.addToQueue(it.id) }
                    selectedSongForMenu = null
                    activeOverlay = ActivePlayerOverlay.PLAYLIST
                },
                onShare = {
                    selectedSongForMenu?.let { playerViewModel.shareTrack(it) }
                    closeOverlays()
                },
                onProperties = {
                    selectedSongForMenu?.let {
                        propertiesTrack = it
                        playerViewModel.enrichTrackForProperties(it)
                        activeOverlay = ActivePlayerOverlay.PROPERTIES
                    }
                },
                onMoveToTrash = {
                    selectedSongForMenu?.let { playerViewModel.moveTrackToTrash(it) }
                    selectedSongForMenu = null
                    activeOverlay = ActivePlayerOverlay.PLAYLIST
                }
            )

            // Sleep timer chip selector sheet
            SleepTimerBottomSheet(
                visible = activeOverlay == ActivePlayerOverlay.SLEEP_TIMER,
                selectedMinutes = state.sleepTimerMinutesSelected,
                statusLabel = state.sleepStatusLabel,
                onSelectMinutes = { mins ->
                    playerViewModel.setSleepTimerMinutes(mins)
                    activeOverlay = ActivePlayerOverlay.NONE
                },
                onClose = closeOverlays
            )

            // Centered Audio Properties modal
            val livePropertiesTrack = propertiesTrack?.let { target ->
                state.queue.tracks.firstOrNull { it.id == target.id } ?: target
            }
            AudioPropertiesModal(
                visible = activeOverlay == ActivePlayerOverlay.PROPERTIES,
                track = livePropertiesTrack,
                onClose = closeOverlays
            )

            // Ringtone permission guidance dialog
            RingtonePermissionDialog(
                visible = state.pendingRingtoneTrack != null,
                onOpenSettings = {
                    runCatching {
                        context.startActivity(AudioActionHelper.buildWriteSettingsIntent(context))
                    }
                },
                onDismiss = { playerViewModel.dismissRingtonePermissionDialog() }
            )

            // Android 13+ notification pre-permission explanation for background playback controls
            BackgroundNotificationPermissionDialog(
                visible = showBgNotificationDialog,
                onAllow = {
                    showBgNotificationDialog = false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        playerViewModel.setBackgroundPlayEnabled(true, notificationBlocked = false)
                    }
                },
                onContinueWithout = {
                    showBgNotificationDialog = false
                    playerViewModel.setBackgroundPlayEnabled(true, notificationBlocked = true)
                }
            )

            // Subtle top-center toast pill (~2.2s)
            AnimatedVisibility(
                visible = state.toastMessage != null,
                enter = fadeIn(tween(220)),
                exit = fadeOut(tween(250)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 64.dp, start = 24.dp, end = 24.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = editorialColors.ink,
                    shadowElevation = 10.dp,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.1f))
                ) {
                    Text(
                        text = state.toastMessage.orEmpty(),
                        fontFamily = EditorialFonts.Sans,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.sp,
                        color = editorialColors.paper,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun EditorialCircleIconButton(
    onClick: () -> Unit,
    contentDescription: String,
    testTag: String,
    content: @Composable () -> Unit
) {
    val colors = LocalEditorialColors.current
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .semantics { this.contentDescription = contentDescription }
            .testTag(testTag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(colors.elevated)
                .border(1.dp, colors.hairline, CircleShape)
        ) {
            content()
        }
    }
}

@Composable
private fun EditorialControlButton(
    active: Boolean,
    visualSizeDp: Int,
    onClick: () -> Unit,
    contentDescription: String,
    testTag: String,
    content: @Composable (tint: Color) -> Unit
) {
    val colors = LocalEditorialColors.current
    val tint = if (active) colors.terracotta else colors.secondary
    val bg = if (active) colors.terracottaTint else Color.Transparent

    IconButton(
        onClick = onClick,
        modifier = Modifier
            .semantics { this.contentDescription = contentDescription }
            .testTag(testTag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(visualSizeDp.dp)
                .clip(CircleShape)
                .background(bg)
        ) {
            content(tint)
        }
    }
}

@Composable
private fun EditorialSeekBar(
    positionMs: Long,
    durationMs: Long,
    isDragging: Boolean,
    enabled: Boolean,
    onScrubStart: (Long) -> Unit,
    onScrubChange: (Long) -> Unit,
    onScrubEnd: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalEditorialColors.current
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    val thumbScale by animateFloatAsState(
        targetValue = if (isDragging) 1.22f else 1f,
        animationSpec = tween(150),
        label = "thumb_scale"
    )
    val fraction = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    var localDragX by remember { mutableFloatStateOf(0f) }

    Column(modifier = modifier) {
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .onSizeChanged { trackWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(enabled, durationMs) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { offset ->
                        val ratio = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                        val target = (ratio * durationMs).toLong()
                        onScrubEnd(target)
                    }
                }
                .pointerInput(enabled, durationMs) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            localDragX = offset.x.coerceIn(0f, trackWidthPx)
                            val target = ((localDragX / trackWidthPx) * durationMs).toLong()
                            onScrubStart(target)
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            localDragX = (localDragX + dragAmount).coerceIn(0f, trackWidthPx)
                            val target = ((localDragX / trackWidthPx) * durationMs).toLong()
                            onScrubChange(target)
                        },
                        onDragEnd = {
                            val target = ((localDragX / trackWidthPx) * durationMs).toLong()
                            onScrubEnd(target)
                        },
                        onDragCancel = {
                            val target = ((localDragX / trackWidthPx) * durationMs).toLong()
                            onScrubEnd(target)
                        }
                    )
                }
                .testTag("player_progress_track")
        ) {
            // 5.dp background track
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(colors.hairline)
            ) {
                // Active terracotta fill
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(colors.terracotta)
                )
            }

            // 14.dp white thumb with 2.5.dp terracotta border, scaling 1.22x while dragging
            val thumbRadiusPx = with(androidx.compose.ui.platform.LocalDensity.current) { 7.dp.toPx() }
            val minThumbX = thumbRadiusPx
            val maxThumbX = (trackWidthPx - thumbRadiusPx).coerceAtLeast(minThumbX)
            val thumbOffsetX = (fraction * trackWidthPx).coerceIn(minThumbX, maxThumbX).roundToInt()
            Box(
                modifier = Modifier
                    .offset { IntOffset(x = thumbOffsetX, y = 0) }
                    .offset(x = (-7).dp)
                    .scale(thumbScale)
                    .size(14.dp)
                    .shadow(3.dp, CircleShape)
                    .clip(CircleShape)
                    .background(colors.surface)
                    .border(2.5.dp, colors.terracotta, CircleShape)
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = AudioFilePolicy.formatTimestamp(positionMs),
                fontFamily = EditorialFonts.Mono,
                fontSize = 11.sp,
                color = colors.secondary,
                modifier = Modifier.testTag("player_elapsed_time")
            )
            Text(
                text = AudioFilePolicy.formatTimestamp(durationMs),
                fontFamily = EditorialFonts.Mono,
                fontSize = 11.sp,
                color = colors.secondary,
                modifier = Modifier.testTag("player_total_time")
            )
        }
    }
}
