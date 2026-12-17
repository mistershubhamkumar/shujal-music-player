package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ads.AdMobManager
import com.example.data.local.PlaylistEntity
import com.example.data.network.VideoDownloadOption
import com.example.model.RingLightAction
import com.example.model.Track
import com.example.model.TrackSourceType
import com.example.model.VideoItem
import com.example.overlay.FloatingOverlayManager
import com.example.player.ShakeDetector
import com.example.ui.components.DynamicIslandBubble
import com.example.ui.components.DynamicIslandCapsule
import com.example.ui.components.InAppCameraRingLightLayer
import com.example.ui.components.LiquidAuroraBackground
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.RingLightHardwareHelper
import com.example.ui.components.UpdateAvailableDialog
import com.example.ui.screens.EditTrackTagsDialog
import com.example.ui.screens.ExploreOnlineScreen
import com.example.ui.screens.GoProScreen
import com.example.ui.screens.HomePlayerScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.NowPlayingScreen
import com.example.ui.screens.ProToolsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TrackOptionsSheet
import com.example.ui.screens.VideoPlayerScreen
import com.example.ui.screens.VideosScreen
import com.example.ui.theme.ShujalMusicTheme
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute
@Serializable data object LibraryRoute
@Serializable data object VideosRoute
@Serializable data object SettingsRoute

private data class NavTab(
    val route: Any,
    val routeName: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val NAV_TABS = listOf(
    NavTab(HomeRoute, "HomeRoute", "Play Music", Icons.Rounded.MusicNote, Icons.Outlined.MusicNote),
    NavTab(LibraryRoute, "LibraryRoute", "Library", Icons.Rounded.LibraryMusic, Icons.Outlined.LibraryMusic),
    NavTab(VideosRoute, "VideosRoute", "Videos", Icons.Rounded.VideoLibrary, Icons.Outlined.VideoLibrary),
    NavTab(SettingsRoute, "SettingsRoute", "Settings", Icons.Rounded.Settings, Icons.Outlined.Settings)
)

@Composable
fun ShujalMusicRoot(
    openNowPlayingOnLaunch: Boolean = false,
    viewModel: MainViewModel = viewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val playback by viewModel.playbackState.collectAsStateWithLifecycle()
    val localTracks by viewModel.localTracks.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val albums by viewModel.albums.collectAsStateWithLifecycle()
    val artists by viewModel.artists.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val genres by viewModel.genres.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val playlistRefs by viewModel.playlistTrackRefs.collectAsStateWithLifecycle()
    val deletedPlaylists by viewModel.recentlyDeletedPlaylists.collectAsStateWithLifecycle()
    val trackStats by viewModel.trackStats.collectAsStateWithLifecycle()
    val onlineFavorites by viewModel.onlineFavorites.collectAsStateWithLifecycle()
    val onlinePlayHistory by viewModel.onlinePlayHistory.collectAsStateWithLifecycle()
    val searchHistory by viewModel.searchHistory.collectAsStateWithLifecycle()
    val listeningSessions by viewModel.listeningSessions.collectAsStateWithLifecycle()
    val excludedFolders by viewModel.excludedFolders.collectAsStateWithLifecycle()
    val smartPlaylists by viewModel.smartPlaylists.collectAsStateWithLifecycle()
    val onlineSearchState by viewModel.onlineSearchState.collectAsStateWithLifecycle()
    val trendingState by viewModel.trendingState.collectAsStateWithLifecycle()
    val lyricsState by viewModel.lyricsState.collectAsStateWithLifecycle()
    val lyricsSourceMode by viewModel.lyricsSourceMode.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val availableUpdate by viewModel.availableUpdate.collectAsStateWithLifecycle()
    val isCheckingUpdate by viewModel.isCheckingUpdate.collectAsStateWithLifecycle()
    val proEntitlement by viewModel.proEntitlement.collectAsStateWithLifecycle()

    val isScanningVideos by viewModel.isScanningVideos.collectAsStateWithLifecycle()
    val offlineVideos by viewModel.offlineVideos.collectAsStateWithLifecycle()
    val favoriteVideoIds by viewModel.favoriteVideoIds.collectAsStateWithLifecycle()
    val favoriteVideos by viewModel.favoriteVideos.collectAsStateWithLifecycle()
    val videoWatchHistory by viewModel.videoWatchHistory.collectAsStateWithLifecycle()
    val videoProgressList by viewModel.videoProgressList.collectAsStateWithLifecycle()
    val onlineVideoSearchState by viewModel.onlineVideoSearchState.collectAsStateWithLifecycle()
    val onlineVideoTrendingState by viewModel.onlineVideoTrendingState.collectAsStateWithLifecycle()
    val activeVideoQueue by viewModel.activeVideoQueue.collectAsStateWithLifecycle()
    val activeVideoIndex by viewModel.activeVideoIndex.collectAsStateWithLifecycle()
    val videoDownloadState by viewModel.videoDownloadState.collectAsStateWithLifecycle()

    var hasAudioPermission by remember { mutableStateOf(checkAudioPermission(context)) }
    var hasVideoPermission by remember { mutableStateOf(checkVideoPermission(context)) }
    var showNowPlaying by remember { mutableStateOf(openNowPlayingOnLaunch && playback.currentTrack != null) }
    var isFloatingVideoMinimized by remember { mutableStateOf(false) }
    var showGoProReason by remember { mutableStateOf<String?>(null) }
    var showProTools by remember { mutableStateOf(false) }
    var pendingCoverPlaylist by remember { mutableStateOf<PlaylistEntity?>(null) }
    val playlistCovers = remember(prefs.customPlaylistCoversJson) {
        viewModel.decodePlaylistCovers(prefs.customPlaylistCoversJson)
    }
    var optionsTrack by remember { mutableStateOf<Track?>(null) }
    var editingTagsTrack by remember { mutableStateOf<Track?>(null) }
    var pendingM3uPlaylist by remember { mutableStateOf<PlaylistEntity?>(null) }
    var pendingDeleteTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var pendingDeleteVideo by remember { mutableStateOf<VideoItem?>(null) }
    var pendingLrcTrack by remember { mutableStateOf<Track?>(null) }
    var ringLightCursorEditing by remember { mutableStateOf(false) }
    var showRingLightSongPopup by remember { mutableStateOf(false) }
    var requestedUpgradeVideoPerm by remember { mutableStateOf(false) }

    LaunchedEffect(activeVideoIndex) {
        if (activeVideoIndex < 0) {
            isFloatingVideoMinimized = false
        }
    }

    // In-app Dynamic Island auto-minimize to movable corner circle bubble
    var isInAppBubbleMinimized by remember { mutableStateOf(false) }
    var islandStartExpanded by remember { mutableStateOf(false) }
    var isInAppIslandExpanded by remember { mutableStateOf(false) }
    var inAppIslandInteractionTick by remember { mutableIntStateOf(0) }
    var wasInAppPlaying by remember { mutableStateOf(false) }
    var bubbleOffsetXPx by remember { mutableStateOf<Float?>(null) }
    var bubbleOffsetYPx by remember { mutableStateOf<Float?>(null) }

    // First-install sequential onboarding steps: 0=audio, 1=video, 2=notifications, 3=floating overlay, 4=done
    var prefsReady by remember { mutableStateOf(false) }
    var onboardingStep by remember { mutableIntStateOf(0) }
    var showOverlayPrompt by remember { mutableStateOf(false) }
    var awaitingOverlayReturn by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }

    val audioPermissionName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    val videoPermissionName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_VIDEO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPermission = granted
        if (granted) viewModel.scanDeviceLibrary()
        onboardingStep = 1
    }

    val videoPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasVideoPermission = granted
        if (granted) viewModel.scanDeviceVideos()
        if (onboardingStep == 1) {
            onboardingStep = 2
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        onboardingStep = 3
    }

    val deleteSenderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && pendingDeleteTracks.isNotEmpty()) {
            viewModel.deleteTracksLegacyOrRefresh(pendingDeleteTracks)
        }
        pendingDeleteTracks = emptyList()
    }

    val deleteVideoSenderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val target = pendingDeleteVideo
        if (result.resultCode == Activity.RESULT_OK && target != null) {
            viewModel.deleteVideoLegacyOrRefresh(target)
        }
        pendingDeleteVideo = null
    }

    val openAudioFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { viewModel.openAndPlayExternalUri(it) } }

    val exportM3uLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/x-mpegurl")
    ) { uri ->
        val pl = pendingM3uPlaylist
        if (uri != null && pl != null) {
            viewModel.exportPlaylistM3u(uri, pl)
        }
        pendingM3uPlaylist = null
    }

    val importLrcLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val target = pendingLrcTrack
        if (uri != null && target != null) {
            viewModel.importLrcFile(target, uri)
        }
        pendingLrcTrack = null
    }

    val pickPlaylistCoverLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val targetPl = pendingCoverPlaylist
        if (uri != null && targetPl != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            viewModel.setPlaylistCover(targetPl.id, uri.toString())
        }
        pendingCoverPlaylist = null
    }

    val pickCustomBgLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            viewModel.setCustomPlayerBackground(uri.toString())
        }
    }

    val shareTracks: (List<Track>) -> Unit = { tracks ->
        val intent = viewModel.buildShareIntent(tracks)
        if (intent != null) {
            runCatching {
                context.startActivity(Intent.createChooser(intent, "Share song(s)"))
            }.onFailure {
                viewModel.showMessage("Unable to share selected song(s)")
            }
        } else {
            viewModel.showMessage("Only downloaded/device audio files can be shared as files")
        }
    }

    val deleteTracks: (List<Track>) -> Unit = { tracks ->
        val localOnly = tracks.filter { it.isLocal }
        if (localOnly.isEmpty()) {
            viewModel.showMessage("Select device songs to delete")
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val pi = viewModel.createDeleteRequestIntent(localOnly)
            if (pi != null) {
                pendingDeleteTracks = localOnly
                deleteSenderLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
            } else {
                viewModel.showMessage("Could not prepare delete request")
            }
        } else {
            viewModel.deleteTracksLegacyOrRefresh(localOnly)
        }
    }

    val deleteVideo: (VideoItem) -> Unit = { video ->
        if (video.isOnline) {
            viewModel.deleteVideoLegacyOrRefresh(video)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val pi = viewModel.createDeleteVideoRequestIntent(video)
            if (pi != null) {
                pendingDeleteVideo = video
                deleteVideoSenderLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
            } else {
                viewModel.deleteVideoLegacyOrRefresh(video)
            }
        } else {
            viewModel.deleteVideoLegacyOrRefresh(video)
        }
    }

    val performRingLightAction: (RingLightAction) -> Unit = { action ->
        when (action) {
            RingLightAction.SONG_POPUP -> showRingLightSongPopup = !showRingLightSongPopup
            RingLightAction.PLAY_PAUSE -> viewModel.togglePlayPause()
            RingLightAction.NEXT_SONG -> viewModel.skipNext()
            RingLightAction.PREVIOUS_SONG -> viewModel.skipPrevious()
            RingLightAction.VOLUME_UP -> RingLightHardwareHelper.adjustMusicVolume(context, AudioManager.ADJUST_RAISE)
            RingLightAction.VOLUME_DOWN -> RingLightHardwareHelper.adjustMusicVolume(context, AudioManager.ADJUST_LOWER)
            RingLightAction.MUTE_TOGGLE -> RingLightHardwareHelper.toggleMute(context)
            RingLightAction.FLASHLIGHT_TORCH -> {
                if (!RingLightHardwareHelper.toggleCameraTorch(context)) {
                    viewModel.showMessage("Camera flashlight unavailable")
                }
            }
            RingLightAction.OPEN_PLAYER -> {
                showRingLightSongPopup = false
                if (playback.currentTrack != null) {
                    showNowPlaying = true
                }
            }
            RingLightAction.NONE -> Unit
        }
    }

    val openOverlaySettings = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
            context.startActivity(intent)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val nowAudio = checkAudioPermission(context)
                val nowVideo = checkVideoPermission(context)
                if (nowAudio) {
                    viewModel.scanDeviceLibrary()
                }
                if (nowVideo) {
                    viewModel.scanDeviceVideos()
                }
                hasAudioPermission = nowAudio
                hasVideoPermission = nowVideo
                if (awaitingOverlayReturn) {
                    awaitingOverlayReturn = false
                    showOverlayPrompt = false
                    onboardingStep = 4
                    viewModel.markOnboardingPermissionsDone()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Small settle delay so DataStore emits persisted value before launching first-time sequential flow
    LaunchedEffect(Unit) {
        delay(120)
        prefsReady = true
    }

    LaunchedEffect(hasAudioPermission) {
        if (hasAudioPermission) {
            viewModel.scanDeviceLibrary()
        }
    }

    LaunchedEffect(hasVideoPermission) {
        if (hasVideoPermission) {
            viewModel.scanDeviceVideos()
        }
    }

    // First-install sequential permission flow: step 0 (audio) -> 1 (video) -> 2 (notifications) -> 3 (overlay) -> done
    LaunchedEffect(prefsReady, prefs.onboardingPermissionsDone, onboardingStep) {
        if (!prefsReady || prefs.onboardingPermissionsDone) return@LaunchedEffect

        when (onboardingStep) {
            0 -> {
                if (!checkAudioPermission(context)) {
                    audioPermissionLauncher.launch(audioPermissionName)
                } else {
                    viewModel.scanDeviceLibrary()
                    onboardingStep = 1
                }
            }
            1 -> {
                if (!checkVideoPermission(context)) {
                    videoPermissionLauncher.launch(videoPermissionName)
                } else {
                    viewModel.scanDeviceVideos()
                    onboardingStep = 2
                }
            }
            2 -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val notifGranted = ContextCompat.checkSelfPermission(
                        context, Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                    if (!notifGranted) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        onboardingStep = 3
                    }
                } else {
                    onboardingStep = 3
                }
            }
            3 -> {
                if (!checkOverlayPermission(context)) {
                    showOverlayPrompt = true
                } else {
                    onboardingStep = 4
                    viewModel.markOnboardingPermissionsDone()
                }
            }
        }
    }

    LaunchedEffect(statusBanner) {
        statusBanner?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    LaunchedEffect(proEntitlement.isPro) {
        AdMobManager.isProUser = proEntitlement.isPro
    }

    DisposableEffect(proEntitlement.isPro, prefs.shakeToSkipEnabled) {
        if (proEntitlement.isPro && prefs.shakeToSkipEnabled) {
            val detector = ShakeDetector(context) {
                viewModel.skipNext()
            }
            detector.start()
            onDispose { detector.stop() }
        } else {
            onDispose {}
        }
    }

    // Reset Dynamic Island bubble when song changes or playback newly resumes
    LaunchedEffect(playback.currentTrack?.id, playback.isPlaying, prefs.dynamicIslandAutoMinimizeBubble) {
        if (!prefs.dynamicIslandAutoMinimizeBubble) {
            isInAppBubbleMinimized = false
            islandStartExpanded = false
            wasInAppPlaying = playback.isPlaying
            return@LaunchedEffect
        }
        val newlyResumed = !wasInAppPlaying && playback.isPlaying
        wasInAppPlaying = playback.isPlaying
        if (newlyResumed) {
            isInAppBubbleMinimized = false
            islandStartExpanded = false
            inAppIslandInteractionTick++
        }
    }
    LaunchedEffect(playback.currentTrack?.id) {
        if (playback.currentTrack != null) {
            isInAppBubbleMinimized = false
            islandStartExpanded = false
            inAppIslandInteractionTick++
        }
    }

    ShujalMusicTheme(
        themeId = prefs.themeId,
        appearanceMode = prefs.appearanceMode,
        customAccentArgb = prefs.customAccentArgb
    ) {
        val navController = rememberNavController()
        val navEntry by navController.currentBackStackEntryAsState()
        val currentRoute = navEntry?.destination?.route.orEmpty()
        val isOnHomeTab = currentRoute.isEmpty() || currentRoute.contains("HomeRoute")
        val favTrackIds = remember(trackStats) { trackStats.filter { it.isFavorite }.map { it.trackId }.toSet() }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp

            LiquidAuroraBackground()

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background.copy(alpha = 0f),
                snackbarHost = { SnackbarHost(snackbarHostState) },
                contentWindowInsets = WindowInsets.navigationBars,
                bottomBar = {
                    if (!useRail) {
                        Column {
                            val activeTrack = playback.currentTrack
                            if (activeTrack != null && !isOnHomeTab) {
                                MiniPlayerBar(
                                    track = activeTrack,
                                    isPlaying = playback.isPlaying,
                                    positionMs = playback.positionMs,
                                    durationMs = playback.durationMs,
                                    onPlayPause = viewModel::togglePlayPause,
                                    onNext = viewModel::skipNext,
                                    onPrevious = viewModel::skipPrevious,
                                    onOpenNowPlaying = { showNowPlaying = true },
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                            ) {
                                NAV_TABS.forEach { tab ->
                                    val selected = currentRoute.contains(tab.routeName) ||
                                        (currentRoute.isEmpty() && tab.route == HomeRoute)
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = {
                                            val navigate = {
                                                navController.navigate(tab.route) {
                                                    popUpTo(navController.graph.startDestinationId) { saveState = true }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                            }
                                            if (!selected && tab.route != HomeRoute) {
                                                AdMobManager.showInterstitialIfReady(context as? Activity) {
                                                    navigate()
                                                }
                                            } else {
                                                navigate()
                                            }
                                        },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = tab.label
                                            )
                                        },
                                        label = { Text(tab.label) },
                                        modifier = Modifier.testTag("nav_${tab.label.lowercase().replace(" ", "_")}")
                                    )
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                    if (useRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                        ) {
                            NAV_TABS.forEach { tab ->
                                val selected = currentRoute.contains(tab.routeName) ||
                                    (currentRoute.isEmpty() && tab.route == HomeRoute)
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = {
                                        val navigate = {
                                            navController.navigate(tab.route) {
                                                popUpTo(navController.graph.startDestinationId) { saveState = true }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        }
                                        if (!selected && tab.route != HomeRoute) {
                                            AdMobManager.showInterstitialIfReady(context as? Activity) {
                                                navigate()
                                            }
                                        } else {
                                            navigate()
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = { Text(tab.label) }
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .statusBarsPadding(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            val activeTrack = playback.currentTrack
                            val inAppIslandActive = activeTrack != null &&
                                prefs.dynamicIslandInAppEnabled &&
                                !isOnHomeTab &&
                                activeVideoIndex < 0

                            LaunchedEffect(
                                inAppIslandActive,
                                activeTrack?.id,
                                playback.isPlaying,
                                prefs.dynamicIslandAutoMinimizeBubble,
                                isInAppBubbleMinimized,
                                isInAppIslandExpanded,
                                inAppIslandInteractionTick
                            ) {
                                if (inAppIslandActive &&
                                    prefs.dynamicIslandAutoMinimizeBubble &&
                                    !isInAppBubbleMinimized &&
                                    playback.isPlaying
                                ) {
                                    delay(if (isInAppIslandExpanded) 6000L else 4000L)
                                    isInAppBubbleMinimized = true
                                    islandStartExpanded = false
                                }
                            }

                            val showFullInAppIsland = inAppIslandActive &&
                                (!prefs.dynamicIslandAutoMinimizeBubble || !isInAppBubbleMinimized)

                            AnimatedVisibility(
                                visible = showFullInAppIsland,
                                enter = slideInVertically { -it } + fadeIn(),
                                exit = slideOutVertically { -it } + fadeOut()
                            ) {
                                if (activeTrack != null) {
                                    val extraTop = if (prefs.ringLightEnabled) {
                                        (FloatingOverlayManager.computeSafeIslandTopDp(
                                            ringLightEnabled = true,
                                            ringLightYDp = prefs.ringLightYDp,
                                            ringLightSizeDp = prefs.ringLightSizeDp
                                        ) - 14f).coerceAtLeast(0f).dp
                                    } else {
                                        0.dp
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 16.dp, end = 16.dp, top = 6.dp + extraTop, bottom = 6.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        DynamicIslandCapsule(
                                            track = activeTrack,
                                            isPlaying = playback.isPlaying,
                                            positionMs = playback.positionMs,
                                            durationMs = playback.durationMs,
                                            visualizerLevels = playback.visualizerLevels,
                                            style = prefs.dynamicIslandStyle,
                                            alwaysExtended = prefs.dynamicIslandAlwaysExtended,
                                            isFloatingOverlay = false,
                                            initialExpanded = islandStartExpanded,
                                            onExpandedChange = { exp ->
                                                isInAppIslandExpanded = exp
                                                inAppIslandInteractionTick++
                                            },
                                            onInteraction = {
                                                inAppIslandInteractionTick++
                                            },
                                            onMinimizeToBubble = if (prefs.dynamicIslandAutoMinimizeBubble) {
                                                {
                                                    isInAppBubbleMinimized = true
                                                    islandStartExpanded = false
                                                }
                                            } else null,
                                            onPlayPause = viewModel::togglePlayPause,
                                            onNext = viewModel::skipNext,
                                            onPrevious = viewModel::skipPrevious,
                                            onOpenPlayer = { showNowPlaying = true }
                                        )
                                    }
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .widthIn(max = 840.dp)
                                    .fillMaxWidth()
                            ) {
                                NavHost(
                                    navController = navController,
                                    startDestination = HomeRoute
                                ) {
                                    composable<HomeRoute> {
                                        val activeId = playback.currentTrack?.id
                                        HomePlayerScreen(
                                            snapshot = playback,
                                            isFavorite = activeId != null && activeId in favTrackIds,
                                            lyricsState = lyricsState,
                                            lyricsSourceMode = lyricsSourceMode,
                                            gesturesEnabled = prefs.gesturesEnabled,
                                            onPlayPause = viewModel::togglePlayPause,
                                            onNext = viewModel::skipNext,
                                            onPrevious = viewModel::skipPrevious,
                                            onSeekTo = viewModel::seekTo,
                                            onCycleRepeat = viewModel::cycleRepeatMode,
                                            onToggleShuffle = viewModel::toggleShuffle,
                                            onToggleFavorite = viewModel::toggleFavorite,
                                            onShareTrack = { shareTracks(listOf(it)) },
                                            onSetSleepTimer = viewModel::setSleepTimer,
                                            onPlayQueueIndex = viewModel::playFromQueue,
                                            onRemoveQueueIndex = viewModel::removeFromQueue,
                                            onLoadLyrics = { tr -> viewModel.loadLyricsForTrack(tr) },
                                            onSelectLyricsSource = viewModel::setLyricsSourceMode,
                                            onPickLrcFile = { tr ->
                                                pendingLrcTrack = tr
                                                importLrcLauncher.launch(arrayOf("text/*", "application/octet-stream", "*/*"))
                                            },
                                            onSaveManualLyrics = viewModel::saveManualLyrics,
                                            onOpenLibrary = {
                                                navController.navigate(LibraryRoute) {
                                                    popUpTo(navController.graph.startDestinationId) { saveState = true }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                            },
                                            onOpenSafFile = { openAudioFileLauncher.launch(arrayOf("audio/*")) },
                                            isPro = proEntitlement.isPro,
                                            customBackgroundUri = prefs.customPlayerBackgroundUri,
                                            activeSleepPresetMinutes = prefs.sleepTimerPresetMinutes,
                                            onRequestPro = { reason -> showGoProReason = reason }
                                        )
                                    }

                                    composable<LibraryRoute> {
                                        LibraryScreen(
                                            isScanning = isScanning,
                                            localTracks = localTracks,
                                            albums = albums,
                                            artists = artists,
                                            folders = folders,
                                            genres = genres,
                                            playlists = playlists,
                                            smartPlaylists = smartPlaylists,
                                            playlistRefs = playlistRefs,
                                            trackStats = trackStats,
                                            currentTrackId = playback.currentTrack?.id,
                                            onRescan = viewModel::scanDeviceLibrary,
                                            onOpenSafFile = { openAudioFileLauncher.launch(arrayOf("audio/*")) },
                                            onPlayTracks = viewModel::playTracks,
                                            onToggleFavorite = viewModel::toggleFavorite,
                                            onOpenTrackOptions = { optionsTrack = it },
                                            onCreatePlaylist = { viewModel.createPlaylist(it) },
                                            onDeletePlaylist = viewModel::deletePlaylist,
                                            onRemoveTrackFromPlaylist = viewModel::removeTrackFromPlaylist,
                                            onExportPlaylistM3u = { pl ->
                                                pendingM3uPlaylist = pl
                                                exportM3uLauncher.launch("${pl.name}.m3u8")
                                            },
                                            onExcludeFolder = viewModel::excludeFolder,
                                            onShareSelectedTracks = shareTracks,
                                            onDeleteSelectedTracks = deleteTracks,
                                            isPro = proEntitlement.isPro,
                                            playlistCovers = playlistCovers,
                                            onPickPlaylistCover = { pl ->
                                                pendingCoverPlaylist = pl
                                                pickPlaylistCoverLauncher.launch(
                                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                )
                                            },
                                            onOpenProTools = { showProTools = true },
                                            onRequestPro = { reason -> showGoProReason = reason },
                                            onlineContent = {
                                                ExploreOnlineScreen(
                                                    onlineSearchState = onlineSearchState,
                                                    trendingState = trendingState,
                                                    onlineFavorites = onlineFavorites,
                                                    onlinePlayHistory = onlinePlayHistory,
                                                    onlinePlaylists = viewModel.onlinePlaylists,
                                                    searchHistory = searchHistory,
                                                    currentTrackId = playback.currentTrack?.id,
                                                    onInitLoad = {
                                                        viewModel.loadTrendingIfNeeded()
                                                    },
                                                    onSearchOnline = viewModel::searchOnline,
                                                    onClearSearchHistory = viewModel::clearSearchHistory,
                                                    onPlayTracks = viewModel::playTracks,
                                                    onToggleFavorite = viewModel::toggleFavorite,
                                                    onOpenTrackOptions = { optionsTrack = it },
                                                    isPro = proEntitlement.isPro
                                                )
                                            }
                                        )
                                    }

                                    composable<VideosRoute> {
                                        LaunchedEffect(hasVideoPermission) {
                                            if (!hasVideoPermission && !requestedUpgradeVideoPerm && prefs.onboardingPermissionsDone) {
                                                requestedUpgradeVideoPerm = true
                                                videoPermissionLauncher.launch(videoPermissionName)
                                            }
                                        }
                                        VideosScreen(
                                            isScanningVideos = isScanningVideos,
                                            hasVideoPermission = hasVideoPermission,
                                            offlineVideos = offlineVideos,
                                            favoriteVideoIds = favoriteVideoIds,
                                            favoriteVideos = favoriteVideos,
                                            videoWatchHistory = videoWatchHistory,
                                            progressList = videoProgressList,
                                            onlineSearchState = onlineVideoSearchState,
                                            onlineTrendingState = onlineVideoTrendingState,
                                            onInitOnlineLoad = {
                                                viewModel.loadTrendingVideosIfNeeded()
                                            },
                                            onRequestVideoPermission = {
                                                videoPermissionLauncher.launch(videoPermissionName)
                                            },
                                            onRescanVideos = viewModel::scanDeviceVideos,
                                            onSearchOnlineVideos = viewModel::searchOnlineVideos,
                                            onPlayDirectUrl = viewModel::playDirectVideoUrl,
                                            onPlayVideos = viewModel::playVideos,
                                            onToggleFavoriteVideo = viewModel::toggleVideoFavorite,
                                            onShareVideo = { vid ->
                                                val shareIntent = viewModel.buildVideoShareIntent(vid)
                                                runCatching {
                                                    context.startActivity(Intent.createChooser(shareIntent, "Share Video"))
                                                }.onFailure {
                                                    viewModel.showMessage("Unable to share video")
                                                }
                                            },
                                            onDeleteVideo = deleteVideo,
                                            onDownloadVideo = viewModel::openVideoDownloadSheet,
                                            onClearVideoHistory = viewModel::clearVideoHistory,
                                            isPro = proEntitlement.isPro
                                        )
                                    }

                                    composable<SettingsRoute> {
                                        SettingsScreen(
                                            prefs = prefs,
                                            entitlement = proEntitlement,
                                            sleepTimerRemainingMs = playback.sleepTimerRemainingMs,
                                            excludedFolders = excludedFolders,
                                            duplicates = viewModel.detectDuplicates(),
                                            onOpenGoPro = { reason -> showGoProReason = reason },
                                            onOpenProTools = { showProTools = true },
                                            onSetShakeToSkip = viewModel::setShakeToSkip,
                                            onSelectTheme = viewModel::selectTheme,
                                            onSetAppearance = viewModel::setAppearanceMode,
                                            onSetCustomAccent = viewModel::setCustomAccent,
                                            onPickCustomPlayerBackground = {
                                                if (!proEntitlement.isPro) {
                                                    showGoProReason = "Custom Player Background is a Pro customization feature"
                                                } else {
                                                    pickCustomBgLauncher.launch(
                                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                    )
                                                }
                                            },
                                            onResetCustomPlayerBackground = { viewModel.setCustomPlayerBackground("") },
                                            onSelectCustomAppIcon = viewModel::setCustomAppIcon,
                                            onSetDynamicIslandOverlay = { enabled ->
                                                viewModel.setDynamicIslandOverlay(enabled)
                                                if (enabled && !checkOverlayPermission(context)) {
                                                    openOverlaySettings()
                                                }
                                            },
                                            onSetDynamicIslandInApp = viewModel::setDynamicIslandInApp,
                                            onSelectDynamicIslandStyle = viewModel::setDynamicIslandStyle,
                                            onSetDynamicIslandAlwaysExtended = viewModel::setDynamicIslandAlwaysExtended,
                                            onSetDynamicIslandAutoMinimizeBubble = viewModel::setDynamicIslandAutoMinimizeBubble,
                                            onSetRingLightEnabled = viewModel::setRingLightEnabled,
                                            onStartRingLightCursorEdit = {
                                                if (!prefs.ringLightEnabled) {
                                                    viewModel.setRingLightEnabled(true)
                                                }
                                                ringLightCursorEditing = true
                                            },
                                            onResetRingLightPosition = viewModel::resetRingLightPosition,
                                            onUpdateRingLightGeometry = viewModel::updateRingLightGeometry,
                                            onSelectRingLightTheme = viewModel::setRingLightTheme,
                                            onUpdateRingLightActions = viewModel::updateRingLightActions,
                                            onPreviewFloatingIsland = {
                                                if (!checkOverlayPermission(context)) {
                                                    openOverlaySettings()
                                                } else {
                                                    viewModel.previewFloatingOverlay()
                                                }
                                            },
                                            onSetGestures = viewModel::setGesturesEnabled,
                                            onSetLockScreenControls = viewModel::setLockScreenControls,
                                            onSetSleepTimer = viewModel::setSleepTimer,
                                            onUpdateAudioSettings = { bal, spd, pch, gap, cf, norm, fade ->
                                                viewModel.updateAudioEngine(
                                                    balance = bal,
                                                    speed = spd,
                                                    pitch = pch,
                                                    gapless = gap,
                                                    crossfadeSec = cf,
                                                    normalization = norm,
                                                    fadePlayPause = fade
                                                )
                                            },
                                            onUpdateEqualizer = viewModel::updateEqualizer,
                                            isCheckingUpdate = isCheckingUpdate,
                                            onCheckForUpdates = { viewModel.checkForAppUpdate(userInitiated = true) },
                                            onIncludeFolder = viewModel::includeFolder,
                                            onShowMessage = viewModel::showMessage
                                        )
                                    }
                                }
                            }

                            if (useRail && playback.currentTrack != null && !isOnHomeTab) {
                                MiniPlayerBar(
                                    track = playback.currentTrack!!,
                                    isPlaying = playback.isPlaying,
                                    positionMs = playback.positionMs,
                                    durationMs = playback.durationMs,
                                    onPlayPause = viewModel::togglePlayPause,
                                    onNext = viewModel::skipNext,
                                    onPrevious = viewModel::skipPrevious,
                                    onOpenNowPlaying = { showNowPlaying = true },
                                    modifier = Modifier
                                        .widthIn(max = 640.dp)
                                        .padding(12.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Full-Screen Now Playing Sheet
            AnimatedVisibility(
                visible = showNowPlaying && playback.currentTrack != null,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut()
            ) {
                BackHandler { showNowPlaying = false }
                val activeId = playback.currentTrack?.id
                NowPlayingScreen(
                    snapshot = playback,
                    isFavorite = activeId != null && activeId in favTrackIds,
                    lyricsState = lyricsState,
                    lyricsSourceMode = lyricsSourceMode,
                    gesturesEnabled = prefs.gesturesEnabled,
                    onClose = { showNowPlaying = false },
                    onPlayPause = viewModel::togglePlayPause,
                    onNext = viewModel::skipNext,
                    onPrevious = viewModel::skipPrevious,
                    onSeekTo = viewModel::seekTo,
                    onToggleShuffle = viewModel::toggleShuffle,
                    onCycleRepeat = viewModel::cycleRepeatMode,
                    onToggleFavorite = viewModel::toggleFavorite,
                    onSetSleepTimer = viewModel::setSleepTimer,
                    onUpdateSpeedPitch = { spd, pch ->
                        viewModel.updateAudioEngine(speed = spd, pitch = pch)
                    },
                    onPlayQueueIndex = viewModel::playFromQueue,
                    onRemoveQueueIndex = viewModel::removeFromQueue,
                    onLoadLyrics = { tr -> viewModel.loadLyricsForTrack(tr) },
                    onSelectLyricsSource = viewModel::setLyricsSourceMode,
                    onPickLrcFile = { tr ->
                        pendingLrcTrack = tr
                        importLrcLauncher.launch(arrayOf("text/*", "application/octet-stream", "*/*"))
                    },
                                                    onSaveManualLyrics = viewModel::saveManualLyrics,
                    isPro = proEntitlement.isPro,
                    customBackgroundUri = prefs.customPlayerBackgroundUri,
                    onRequestPro = { reason -> showGoProReason = reason }
                )
            }

            // Built-In Offline & Online Video Player (Full-Screen or Draggable Floating Mini Mode)
            AnimatedVisibility(
                visible = activeVideoIndex >= 0 && activeVideoQueue.isNotEmpty(),
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut()
            ) {
                if (!isFloatingVideoMinimized) {
                    BackHandler { viewModel.closeVideoPlayer() }
                }
                VideoPlayerScreen(
                    queue = activeVideoQueue,
                    currentIndex = activeVideoIndex.coerceIn(0, (activeVideoQueue.size - 1).coerceAtLeast(0)),
                    favoriteVideoIds = favoriteVideoIds,
                    progressList = videoProgressList,
                    isPro = proEntitlement.isPro,
                    onRequestPro = { reason -> showGoProReason = reason },
                    onPlayVideoInBackgroundAudio = { vid, streamUri, posMs ->
                        val audioUri = streamUri ?: vid.uri
                        val track = Track(
                            id = "vid_bg_${vid.id}",
                            title = vid.title,
                            artist = vid.subtitle,
                            album = "Video Background Audio",
                            durationMs = vid.durationMs,
                            uri = audioUri,
                            artworkUri = vid.thumbnailUri,
                            sourceType = TrackSourceType.EXTERNAL_URI
                        )
                        viewModel.playSingleTrack(track)
                        if (posMs > 1000L) {
                            viewModel.seekTo(posMs)
                        }
                        viewModel.showMessage("Playing video audio in background")
                    },
                    onDownloadVideo = viewModel::openVideoDownloadSheet,
                    isFloatingMinimized = isFloatingVideoMinimized,
                    onToggleFloatingMinimized = { isFloatingVideoMinimized = it },
                    onSwitchVideo = viewModel::switchVideoQueueIndex,
                    onClose = {
                        isFloatingVideoMinimized = false
                        viewModel.closeVideoPlayer()
                    },
                    onSaveProgress = viewModel::saveVideoProgress,
                    onToggleFavorite = viewModel::toggleVideoFavorite,
                    onShareVideo = { vid ->
                        val shareIntent = viewModel.buildVideoShareIntent(vid)
                        runCatching {
                            context.startActivity(Intent.createChooser(shareIntent, "Share Video"))
                        }.onFailure {
                            viewModel.showMessage("Unable to share video")
                        }
                    },
                    onShowMessage = viewModel::showMessage,
                    onResolveYouTubeStream = viewModel::resolveYouTubeStream
                )
            }

            // Draggable Floating Corner Circle Bubble when Dynamic Island auto-minimizes
            val bubbleTrack = playback.currentTrack
            val showInAppBubble = bubbleTrack != null &&
                prefs.dynamicIslandInAppEnabled &&
                prefs.dynamicIslandAutoMinimizeBubble &&
                isInAppBubbleMinimized &&
                !isOnHomeTab &&
                !showNowPlaying &&
                activeVideoIndex < 0

            if (showInAppBubble && bubbleTrack != null) {
                val density = LocalDensity.current
                val bubbleSizePx = with(density) { 50.dp.toPx() }
                val marginPx = with(density) { 14.dp.toPx() }
                val defaultTopPx = with(density) { 78.dp.toPx() }
                val bottomSafePx = with(density) { 96.dp.toPx() }
                val maxX = (constraints.maxWidth.toFloat() - bubbleSizePx).coerceAtLeast(0f)
                val maxY = (constraints.maxHeight.toFloat() - bubbleSizePx - bottomSafePx).coerceAtLeast(0f)
                val curX = (bubbleOffsetXPx ?: (maxX - marginPx)).coerceIn(0f, maxX)
                val curY = (bubbleOffsetYPx ?: defaultTopPx).coerceIn(0f, maxY)

                DynamicIslandBubble(
                    track = bubbleTrack,
                    isPlaying = playback.isPlaying,
                    visualizerLevels = playback.visualizerLevels,
                    style = prefs.dynamicIslandStyle,
                    isFloatingOverlay = false,
                    onClick = {
                        islandStartExpanded = true
                        isInAppBubbleMinimized = false
                        inAppIslandInteractionTick++
                    },
                    onDragDelta = { dx, dy ->
                        val baseX = bubbleOffsetXPx ?: (maxX - marginPx)
                        val baseY = bubbleOffsetYPx ?: defaultTopPx
                        bubbleOffsetXPx = (baseX + dx).coerceIn(0f, maxX)
                        bubbleOffsetYPx = (baseY + dy).coerceIn(0f, maxY)
                    },
                    modifier = Modifier.offset {
                        IntOffset(curX.roundToInt(), curY.roundToInt())
                    }
                )
            }

            // Permanent Camera Ring Light & Interactive Gesture Layer
            InAppCameraRingLightLayer(
                visible = (prefs.ringLightEnabled || ringLightCursorEditing) && activeVideoIndex < 0,
                isPositionEditing = ringLightCursorEditing,
                xFraction = prefs.ringLightXFraction,
                yDp = prefs.ringLightYDp,
                sizeDp = prefs.ringLightSizeDp,
                thicknessDp = prefs.ringLightThicknessDp,
                theme = prefs.ringLightTheme,
                currentTrack = playback.currentTrack,
                isPlaying = playback.isPlaying,
                visualizerLevel = playback.visualizerLevels.firstOrNull() ?: 0.5f,
                showSongPopup = showRingLightSongPopup,
                onTap = { performRingLightAction(prefs.ringLightTapAction) },
                onSwipeLeft = { performRingLightAction(prefs.ringLightSwipeLeftAction) },
                onSwipeRight = { performRingLightAction(prefs.ringLightSwipeRightAction) },
                onSwipeUp = { performRingLightAction(prefs.ringLightSwipeUpAction) },
                onSwipeDown = { performRingLightAction(prefs.ringLightSwipeDownAction) },
                onPositionChanged = { newX, newY ->
                    viewModel.updateRingLightGeometry(xFraction = newX, yDp = newY)
                },
                onDoneEditing = {
                    ringLightCursorEditing = false
                    viewModel.showMessage("Camera Ring Light position locked")
                },
                onPlayPause = viewModel::togglePlayPause,
                onPrevious = viewModel::skipPrevious,
                onNext = viewModel::skipNext,
                onOpenPlayer = {
                    showRingLightSongPopup = false
                    if (playback.currentTrack != null) showNowPlaying = true
                },
                onDismissPopup = { showRingLightSongPopup = false }
            )

            // Step 3 of First-Launch Onboarding: Floating Player Setup
            if (showOverlayPrompt) {
                AlertDialog(
                    onDismissRequest = {
                        showOverlayPrompt = false
                        onboardingStep = 4
                        viewModel.markOnboardingPermissionsDone()
                    },
                    title = { Text("Floating Mini Player") },
                    text = {
                        Text("Allow Shujal Music to display the Dynamic Island player & Camera Ring Light at the top of your screen when listening in the background.")
                    },
                    confirmButton = {
                        Button(onClick = {
                            awaitingOverlayReturn = true
                            openOverlaySettings()
                        }) {
                            Text("Allow")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = {
                            showOverlayPrompt = false
                            onboardingStep = 4
                            viewModel.markOnboardingPermissionsDone()
                        }) {
                            Text("Later")
                        }
                    }
                )
            }

            // Track Action Sheet & Tag Editor
            optionsTrack?.let { selected ->
                TrackOptionsSheet(
                    track = selected,
                    isFavorite = selected.id in favTrackIds,
                    playlists = playlists,
                    onDismiss = { optionsTrack = null },
                    onPlayNext = { viewModel.addToQueueNext(selected) },
                    onToggleFavorite = { viewModel.toggleFavorite(selected) },
                    onShare = { shareTracks(listOf(selected)) },
                    onAddToPlaylist = { pid -> viewModel.addTrackToPlaylist(pid, selected) },
                    onCreatePlaylist = { name -> viewModel.createPlaylist(name, selected) },
                    onEditTags = { editingTagsTrack = selected },
                    onDownloadTrack = if (!selected.isLocal) {
                        { viewModel.downloadOnlineTrack(selected) }
                    } else null,
                    onSetRingtone = {
                        if (!viewModel.canWriteSystemSettings() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                                Uri.parse("package:${context.packageName}")
                            )
                            context.startActivity(intent)
                            viewModel.showMessage("Allow ringtone changes in system screen")
                        } else {
                            viewModel.setAsRingtone(selected)
                        }
                    }
                )
            }

            editingTagsTrack?.let { track ->
                EditTrackTagsDialog(
                    track = track,
                    onDismiss = { editingTagsTrack = null },
                    onSave = { title, artist, album, genre ->
                        viewModel.updateTrackTags(track, title, artist, album, genre)
                    }
                )
            }

            availableUpdate?.let { update ->
                UpdateAvailableDialog(
                    update = update,
                    onUpdateNow = {
                        val targetUrl = update.downloadPageUrl.ifBlank { update.apkDownloadUrl }
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)))
                        }.onFailure {
                            viewModel.showMessage("Could not open browser for update")
                        }
                        if (!update.forceUpdate) {
                            viewModel.dismissUpdateDialog()
                        }
                    },
                    onDismiss = viewModel::dismissUpdateDialog
                )
            }

            // Exclusive Pro Tools Suite (Vault, Trimmer, Ringtone, Video-to-MP3, Audio Info, QR Share, Duplicates)
            AnimatedVisibility(
                visible = showProTools && proEntitlement.isPro,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut()
            ) {
                BackHandler { showProTools = false }
                ProToolsScreen(
                    localTracks = localTracks,
                    currentTrack = playback.currentTrack,
                    offlineVideos = offlineVideos,
                    playlists = playlists,
                    playlistRefs = playlistRefs,
                    duplicates = viewModel.detectDuplicates(),
                    privateVaultPinHash = prefs.privateVaultPinHash,
                    onSetPrivateVaultPinHash = viewModel::setPrivateVaultPinHash,
                    onPlayVaultTrack = { tr ->
                        viewModel.playSingleTrack(tr)
                        showProTools = false
                    },
                    onPlayVaultVideo = { vid ->
                        viewModel.playVideos(listOf(vid), 0)
                        showProTools = false
                    },
                    onSetRingtone = { selected ->
                        if (!viewModel.canWriteSystemSettings() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                                Uri.parse("package:${context.packageName}")
                            )
                            context.startActivity(intent)
                            viewModel.showMessage("Allow ringtone changes in system screen")
                        } else {
                            viewModel.setAsRingtone(selected)
                        }
                    },
                    onDeleteDuplicateTracks = deleteTracks,
                    onImportPlaylistFromQr = viewModel::importPlaylistFromQrPayload,
                    onRescanMedia = viewModel::scanDeviceLibrary,
                    onShowMessage = viewModel::showMessage,
                    onClose = { showProTools = false }
                )
            }

            // Online Video / Audio Download Quality & Size Picker
            videoDownloadState?.let { dlState ->
                VideoDownloadDialog(
                    state = dlState,
                    isPro = proEntitlement.isPro,
                    onRequestPro = { reason -> showGoProReason = reason },
                    onSelectOption = { option -> viewModel.startVideoDownload(option) },
                    onDismiss = viewModel::dismissVideoDownloadSheet
                )
            }

            // Shujal Pro Purchase (UPI ₹1 / ₹10) & Per-Device Code Activation Screen
            AnimatedVisibility(
                visible = showGoProReason != null,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut()
            ) {
                BackHandler { showGoProReason = null }
                GoProScreen(
                    entitlement = proEntitlement,
                    lockedReason = showGoProReason?.takeIf { it.isNotBlank() },
                    onActivateCode = viewModel::activateProCode,
                    onOpenProTools = {
                        showGoProReason = null
                        if (proEntitlement.isPro) {
                            showProTools = true
                        }
                    },
                    onShowMessage = viewModel::showMessage,
                    onClose = { showGoProReason = null }
                )
            }
        }
    }
}

private enum class DownloadFilterTab(val label: String) {
    ALL("All"),
    VIDEO("Video"),
    AUDIO("Audio")
}

@Composable
private fun VideoDownloadDialog(
    state: VideoDownloadUiState,
    isPro: Boolean,
    onRequestPro: (String) -> Unit,
    onSelectOption: (VideoDownloadOption) -> Unit,
    onDismiss: () -> Unit
) {
    var filterTab by remember(state.video.id) { mutableStateOf(DownloadFilterTab.ALL) }
    val filteredOptions = remember(state.options, filterTab) {
        when (filterTab) {
            DownloadFilterTab.ALL -> state.options
            DownloadFilterTab.VIDEO -> state.options.filter { !it.isAudioOnly }
            DownloadFilterTab.AUDIO -> state.options.filter { it.isAudioOnly }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Download Video / Audio",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = state.video.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (state.isDownloading) {
                    Text(
                        text = "Downloading ${state.activeOptionLabel} (${(state.progress * 100).roundToInt()}%)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    LinearProgressIndicator(
                        progress = { state.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else if (state.isLoadingOptions) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Checking available qualities & file sizes...",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                } else {
                    state.error?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    if (state.options.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DownloadFilterTab.entries.forEach { tab ->
                                FilterChip(
                                    selected = filterTab == tab,
                                    onClick = { filterTab = tab },
                                    label = { Text(tab.label) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                )
                            }
                        }

                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(250.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(filteredOptions, key = { it.id }) { option ->
                                val lockedByPro = option.isHd720Plus && !isPro
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                        .clickable {
                                            if (lockedByPro) {
                                                onRequestPro("HD 720p/1080p video download requires Shujal Pro")
                                            } else {
                                                onSelectOption(option)
                                            }
                                        }
                                        .testTag("download_option_${option.id}")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = if (option.isAudioOnly) {
                                                Icons.Rounded.AudioFile
                                            } else {
                                                Icons.Rounded.VideoFile
                                            },
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${option.qualityLabel} • ${option.formatLabel}",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${option.formattedSize} • ${if (option.isAudioOnly) "Saves to Music" else "Saves to Movies"}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (lockedByPro) {
                                            Icon(
                                                imageVector = Icons.Rounded.WorkspacePremium,
                                                contentDescription = "Pro HD quality",
                                                tint = MaterialTheme.colorScheme.tertiary
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Rounded.Download,
                                                contentDescription = "Download ${option.qualityLabel}",
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(if (state.isDownloading) "Hide" else "Close")
            }
        }
    )
}

private fun checkAudioPermission(context: Context): Boolean {
    val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
}

private fun checkVideoPermission(context: Context): Boolean {
    val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_VIDEO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
}

private fun checkOverlayPermission(context: Context): Boolean {
    return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
}
