package com.example.ui

import android.Manifest
import android.app.Application
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.ads.AdMobManager
import com.example.data.local.AppDatabase
import com.example.data.local.ExcludedFolderEntity
import com.example.data.local.ListeningSessionEntity
import com.example.data.local.PlaylistEntity
import com.example.data.local.PlaylistTrackCrossRef
import com.example.data.local.PreferencesRepository
import com.example.data.local.RecentlyDeletedPlaylistEntity
import com.example.data.local.SearchHistoryEntity
import com.example.data.local.TrackStatsEntity
import com.example.data.local.UserPreferences
import com.example.data.local.VideoPlaybackProgressEntity
import com.example.data.network.AppUpdateChecker
import com.example.data.network.AppUpdateInfo
import com.example.data.network.OnlineMusicRepository
import com.example.data.network.OnlineVideoRepository
import com.example.data.network.VideoDownloadOption
import com.example.data.repository.MusicRepository
import com.example.data.scanner.LocalMusicScanner
import com.example.model.AlbumGroup
import com.example.model.ArtistGroup
import com.example.model.DynamicIslandStyle
import com.example.model.EqPreset
import com.example.model.FolderGroup
import com.example.model.GenreGroup
import com.example.model.LyricsData
import com.example.model.LyricsSourceMode
import com.example.model.RepeatModeState
import com.example.model.RingLightAction
import com.example.model.RingLightTheme
import com.example.model.SmartPlaylist
import com.example.model.ThemeAppearanceMode
import com.example.model.Track
import com.example.model.VideoItem
import com.example.player.MusicPlayerController
import com.example.player.PlaybackSnapshot
import com.example.player.PlaybackStateHolder
import com.example.pro.ProEntitlement
import com.example.pro.ProLicenseManager
import com.example.pro.ProVerificationResult
import com.example.ui.theme.ThemeCatalog
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

sealed interface AsyncLoadState<out T> {
    data object Idle : AsyncLoadState<Nothing>
    data object Loading : AsyncLoadState<Nothing>
    data class Success<T>(val data: T) : AsyncLoadState<T>
    data class Error(val message: String) : AsyncLoadState<Nothing>
}

data class VideoDownloadUiState(
    val video: VideoItem,
    val isLoadingOptions: Boolean = true,
    val options: List<VideoDownloadOption> = emptyList(),
    val error: String? = null,
    val isDownloading: Boolean = false,
    val progress: Float = 0f,
    val activeOptionLabel: String = ""
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val dao = AppDatabase.getInstance(application).musicDao()
    private val scanner = LocalMusicScanner(application)
    private val onlineRepo = OnlineMusicRepository()
    private val onlineVideoRepo = OnlineVideoRepository()
    private val musicRepo = MusicRepository(application, dao, scanner, onlineRepo)
    private val prefsRepo = PreferencesRepository(application)
    private val playerController = MusicPlayerController(application)

    val playbackState: StateFlow<PlaybackSnapshot> = PlaybackStateHolder.state

    val preferences: StateFlow<UserPreferences> = prefsRepo.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPreferences())

    private val _deviceRequestId = MutableStateFlow(
        ProLicenseManager.computeDeviceRequestId(application, "")
    )

    private val entitlementTicker = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(60_000L)
        }
    }

    val proEntitlement: StateFlow<ProEntitlement> = combine(
        preferences,
        _deviceRequestId,
        entitlementTicker
    ) { prefs, reqId, nowMs ->
        val effectiveReqId = if (prefs.proDeviceSeed.isNotBlank()) {
            ProLicenseManager.computeDeviceRequestId(application, prefs.proDeviceSeed)
        } else {
            reqId
        }
        ProLicenseManager.evaluateStoredEntitlement(
            storedCode = prefs.proUnlockCode,
            requestId = effectiveReqId,
            nowMs = nowMs,
            lastSeenClockMs = prefs.proLastClockMs
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        ProEntitlement(isPro = false, requestId = _deviceRequestId.value)
    )

    private val _rawLocalTracks = MutableStateFlow<List<Track>>(emptyList())
    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    val trackStats: StateFlow<List<TrackStatsEntity>> = musicRepo.allTrackStats
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playlists: StateFlow<List<PlaylistEntity>> = musicRepo.playlists
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playlistTrackRefs: StateFlow<List<PlaylistTrackCrossRef>> = musicRepo.playlistTrackRefs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentlyDeletedPlaylists: StateFlow<List<RecentlyDeletedPlaylistEntity>> =
        musicRepo.recentlyDeletedPlaylists
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val onlineFavorites: StateFlow<List<Track>> = musicRepo.onlineFavorites
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val searchHistory: StateFlow<List<SearchHistoryEntity>> = musicRepo.searchHistory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val listeningSessions: StateFlow<List<ListeningSessionEntity>> = musicRepo.listeningSessions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val excludedFolders: StateFlow<List<ExcludedFolderEntity>> = musicRepo.excludedFolders
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val onlinePlayHistory: StateFlow<List<Track>> = musicRepo.onlinePlayHistory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val localTracks: StateFlow<List<Track>> = combine(_rawLocalTracks, trackStats) { raw, stats ->
        val statMap = stats.associateBy { it.trackId }
        raw.map { t ->
            val st = statMap[t.id]
            if (st == null) t
            else t.copy(
                title = st.customTitle ?: t.title,
                artist = st.customArtist ?: t.artist,
                album = st.customAlbum ?: t.album,
                genre = st.customGenre ?: t.genre
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val albums: StateFlow<List<AlbumGroup>> = combine(localTracks) { (tracks) ->
        tracks.groupBy { it.albumId to it.album }.map { (key, list) ->
            AlbumGroup(
                id = key.first,
                name = key.second,
                artist = list.first().artist,
                artworkUri = list.firstNotNullOfOrNull { it.artworkUri },
                tracks = list
            )
        }.sortedBy { it.name.lowercase() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val artists: StateFlow<List<ArtistGroup>> = combine(localTracks) { (tracks) ->
        tracks.groupBy { it.artist }.map { (artist, list) ->
            ArtistGroup(
                name = artist,
                artworkUri = list.firstNotNullOfOrNull { it.artworkUri },
                albumCount = list.map { it.album }.distinct().size,
                tracks = list
            )
        }.sortedBy { it.name.lowercase() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val folders: StateFlow<List<FolderGroup>> = combine(localTracks) { (tracks) ->
        tracks.groupBy { it.folderPath }.map { (path, list) ->
            FolderGroup(
                path = path,
                name = path.trimEnd('/').substringAfterLast('/', "Device Storage"),
                tracks = list
            )
        }.sortedBy { it.name.lowercase() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val genres: StateFlow<List<GenreGroup>> = combine(localTracks) { (tracks) ->
        tracks.groupBy { it.genre }.map { (genre, list) ->
            GenreGroup(name = genre, tracks = list)
        }.sortedByDescending { it.tracks.size }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val smartPlaylists: StateFlow<List<SmartPlaylist>> = combine(
        localTracks,
        onlineFavorites,
        trackStats
    ) { local, onlineFavs, stats ->
        val allTracks = (local + onlineFavs).distinctBy { it.id }
        val statsMap = stats.associateBy { it.trackId }
        musicRepo.buildSmartPlaylists(allTracks, statsMap)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _onlineSearchState = MutableStateFlow<AsyncLoadState<List<Track>>>(AsyncLoadState.Idle)
    val onlineSearchState: StateFlow<AsyncLoadState<List<Track>>> = _onlineSearchState.asStateFlow()

    private val _trendingState = MutableStateFlow<AsyncLoadState<List<Track>>>(AsyncLoadState.Idle)
    val trendingState: StateFlow<AsyncLoadState<List<Track>>> = _trendingState.asStateFlow()

    private val _lyricsState = MutableStateFlow<AsyncLoadState<LyricsData>>(AsyncLoadState.Idle)
    val lyricsState: StateFlow<AsyncLoadState<LyricsData>> = _lyricsState.asStateFlow()

    private val _lyricsSourceMode = MutableStateFlow(LyricsSourceMode.SYNCED_LRC)
    val lyricsSourceMode: StateFlow<LyricsSourceMode> = _lyricsSourceMode.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val updateChecker = AppUpdateChecker()
    private val _availableUpdate = MutableStateFlow<AppUpdateInfo?>(null)
    val availableUpdate: StateFlow<AppUpdateInfo?> = _availableUpdate.asStateFlow()

    private val _isCheckingUpdate = MutableStateFlow(false)
    val isCheckingUpdate: StateFlow<Boolean> = _isCheckingUpdate.asStateFlow()

    // Video Player & Library State
    private val _mediaStoreVideos = MutableStateFlow<List<VideoItem>>(emptyList())
    private val _isScanningVideos = MutableStateFlow(false)
    val isScanningVideos: StateFlow<Boolean> = _isScanningVideos.asStateFlow()

    private val savedVideoEntities = musicRepo.savedVideos
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val offlineVideos: StateFlow<List<VideoItem>> = combine(savedVideoEntities, _mediaStoreVideos) { saved, mediaStore ->
        val importedOffline = saved.filter { !it.isOnline }.mapNotNull { musicRepo.decodeVideo(it.videoJson) }
        (importedOffline + mediaStore).distinctBy { it.uri }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteVideoIds: StateFlow<Set<String>> = combine(savedVideoEntities) { (saved) ->
        saved.filter { it.isFavorite }.map { it.videoId }.toSet()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val favoriteVideos: StateFlow<List<VideoItem>> = combine(savedVideoEntities) { (saved) ->
        saved.filter { it.isFavorite }.mapNotNull { musicRepo.decodeVideo(it.videoJson) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val videoProgressList: StateFlow<List<VideoPlaybackProgressEntity>> = musicRepo.videoProgressList
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val videoWatchHistory: StateFlow<List<Pair<VideoItem, VideoPlaybackProgressEntity>>> = combine(videoProgressList) { (entries) ->
        entries.mapNotNull { entry ->
            musicRepo.decodeVideo(entry.videoJson)?.let { it to entry }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _onlineVideoSearchState = MutableStateFlow<AsyncLoadState<List<VideoItem>>>(AsyncLoadState.Idle)
    val onlineVideoSearchState: StateFlow<AsyncLoadState<List<VideoItem>>> = _onlineVideoSearchState.asStateFlow()

    private val _onlineVideoTrendingState = MutableStateFlow<AsyncLoadState<List<VideoItem>>>(AsyncLoadState.Idle)
    val onlineVideoTrendingState: StateFlow<AsyncLoadState<List<VideoItem>>> = _onlineVideoTrendingState.asStateFlow()

    private val _activeVideoQueue = MutableStateFlow<List<VideoItem>>(emptyList())
    val activeVideoQueue: StateFlow<List<VideoItem>> = _activeVideoQueue.asStateFlow()

    private val _activeVideoIndex = MutableStateFlow(-1)
    val activeVideoIndex: StateFlow<Int> = _activeVideoIndex.asStateFlow()

    private val _videoDownloadState = MutableStateFlow<VideoDownloadUiState?>(null)
    val videoDownloadState: StateFlow<VideoDownloadUiState?> = _videoDownloadState.asStateFlow()

    val onlinePlaylists: List<Pair<String, String>> = listOf(
        "Hindi Romantic Hits" to "hindi romantic arijit",
        "Bollywood Lofi & Chill" to "bollywood lofi chill",
        "Punjabi & Desi Party" to "punjabi hindi remix",
        "90s Evergreen Hindi" to "90s hindi retro songs",
        "Sufi & Unplugged Soul" to "hindi sufi acoustic unplugged"
    )

    private var scanJob: Job? = null
    private var mediaObserverJob: Job? = null
    private var videoObserverJob: Job? = null

    private val audioMediaObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            if (!hasAudioPermission()) return
            mediaObserverJob?.cancel()
            mediaObserverJob = viewModelScope.launch {
                delay(450L)
                scanDeviceLibrary()
            }
        }
    }

    private val videoMediaObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            if (!hasVideoPermission()) return
            videoObserverJob?.cancel()
            videoObserverJob = viewModelScope.launch {
                delay(450L)
                scanDeviceVideos()
            }
        }
    }

    init {
        playerController.connect()
        runCatching {
            application.contentResolver.registerContentObserver(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                true,
                audioMediaObserver
            )
            application.contentResolver.registerContentObserver(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                true,
                videoMediaObserver
            )
        }
        if (hasAudioPermission()) {
            scanDeviceLibrary()
        } else if (hasVideoPermission()) {
            scanDeviceVideos()
        }
        // Silently check GitHub for a newer APK release shortly after app launch
        viewModelScope.launch {
            delay(1800L)
            checkForAppUpdate(userInitiated = false)
        }
        viewModelScope.launch {
            val seed = prefsRepo.ensureProDeviceSeed(UUID.randomUUID().toString())
            _deviceRequestId.value = ProLicenseManager.computeDeviceRequestId(application, seed)
            prefsRepo.bumpProClockSeen(System.currentTimeMillis())
        }
        viewModelScope.launch {
            proEntitlement.collect { entitlement ->
                AdMobManager.isProUser = entitlement.isPro
                PlaybackStateHolder.isProActive = entitlement.isPro
            }
        }
        viewModelScope.launch {
            combine(prefsRepo.preferencesFlow, proEntitlement) { prefs, ent ->
                prefs to ent.isPro
            }.collect { (prefs, isPro) ->
                PlaybackStateHolder.update { current ->
                    current.copy(
                        shuffleEnabled = prefs.shuffleEnabled,
                        repeatMode = prefs.repeatMode,
                        playbackSpeed = if (isPro) prefs.playbackSpeed.coerceIn(0.25f, 4f) else prefs.playbackSpeed.coerceIn(0.5f, 2f),
                        playbackPitch = prefs.playbackPitch,
                        overlayEnabled = isPro && prefs.dynamicIslandOverlayEnabled,
                        inAppIslandEnabled = prefs.dynamicIslandInAppEnabled,
                        islandStyle = if (isPro) prefs.dynamicIslandStyle else DynamicIslandStyle.CLASSIC_PILL,
                        islandAlwaysExtended = isPro && prefs.dynamicIslandAlwaysExtended,
                        islandAutoMinimizeBubble = prefs.dynamicIslandAutoMinimizeBubble,
                        ringLightEnabled = prefs.ringLightEnabled,
                        ringLightXFraction = prefs.ringLightXFraction,
                        ringLightYDp = prefs.ringLightYDp,
                        ringLightSizeDp = prefs.ringLightSizeDp,
                        ringLightThicknessDp = prefs.ringLightThicknessDp,
                        ringLightTheme = prefs.ringLightTheme,
                        ringLightTapAction = prefs.ringLightTapAction,
                        ringLightSwipeLeftAction = prefs.ringLightSwipeLeftAction,
                        ringLightSwipeRightAction = prefs.ringLightSwipeRightAction,
                        ringLightSwipeUpAction = prefs.ringLightSwipeUpAction,
                        ringLightSwipeDownAction = prefs.ringLightSwipeDownAction,
                        themeId = if (isPro || ThemeCatalog.isFreeTheme(prefs.themeId)) prefs.themeId else "classic_mist",
                        appearanceMode = prefs.appearanceMode,
                        customAccentArgb = if (isPro) prefs.customAccentArgb else null
                    )
                }
            }
        }
    }

    private fun hasAudioPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(
            getApplication(),
            perm
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasVideoPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(
            getApplication(),
            perm
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun scanDeviceLibrary() {
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _isScanning.value = true
            val excluded = runCatching {
                musicRepo.excludedFolders.first().map { it.folderPath }.toSet()
            }.getOrElse { excludedFolders.value.map { it.folderPath }.toSet() }
            val scanned = musicRepo.scanLocalTracks(excluded)
            _rawLocalTracks.value = scanned
            // Auto-load the queue with local tracks if nothing is currently queued (no preloaded online songs)
            if (playbackState.value.currentTrack == null && scanned.isNotEmpty()) {
                PlaybackStateHolder.update {
                    it.copy(
                        queue = scanned,
                        currentIndex = 0,
                        currentTrack = scanned.first(),
                        durationMs = scanned.first().durationMs
                    )
                }
            }
            _isScanning.value = false
        }
        scanDeviceVideos()
    }

    fun scanDeviceVideos() {
        if (!hasVideoPermission()) {
            _mediaStoreVideos.value = emptyList()
            return
        }
        viewModelScope.launch {
            _isScanningVideos.value = true
            _mediaStoreVideos.value = musicRepo.scanMediaStoreVideos()
            _isScanningVideos.value = false
        }
    }

    fun createDeleteVideoRequestIntent(video: VideoItem): PendingIntent? =
        musicRepo.createDeleteVideoRequestIntent(video)

    fun deleteVideoLegacyOrRefresh(video: VideoItem) {
        viewModelScope.launch {
            if (video.isOnline) {
                musicRepo.removeSavedVideo(video.id)
                showMessage("Removed \"${video.title}\" from list")
                return@launch
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                val ok = musicRepo.deleteVideoLegacy(video)
                if (ok) {
                    musicRepo.removeSavedVideo(video.id)
                    showMessage("Deleted \"${video.title}\"")
                } else {
                    showMessage("Could not delete \"${video.title}\"")
                }
            } else {
                musicRepo.removeSavedVideo(video.id)
                showMessage("Deleted \"${video.title}\"")
            }
            _mediaStoreVideos.value = _mediaStoreVideos.value.filterNot { it.id == video.id }
            scanDeviceVideos()
        }
    }

    suspend fun resolveYouTubeStream(youtubeId: String): String? =
        onlineVideoRepo.resolveDirectPlayableUrl(youtubeId)

    fun toggleVideoFavorite(video: VideoItem) {
        viewModelScope.launch {
            val fav = musicRepo.toggleVideoFavorite(video)
            showMessage(if (fav) "Saved video to Favourites" else "Removed from Favourite Videos")
        }
    }

    fun playVideos(videos: List<VideoItem>, startIndex: Int = 0) {
        if (videos.isEmpty()) return
        playerController.pauseIfPlaying()
        _activeVideoQueue.value = videos
        _activeVideoIndex.value = startIndex.coerceIn(0, videos.lastIndex)
    }

    fun playDirectVideoUrl(url: String, title: String = "") {
        val clean = url.trim()
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
            showMessage("Please enter a valid http:// or https:// video URL")
            return
        }
        val item = onlineVideoRepo.buildDirectUrlVideo(clean, title)
        playVideos(listOf(item), 0)
    }

    fun switchVideoQueueIndex(index: Int) {
        val q = _activeVideoQueue.value
        if (index in q.indices) {
            _activeVideoIndex.value = index
        }
    }

    fun closeVideoPlayer() {
        _activeVideoIndex.value = -1
        _activeVideoQueue.value = emptyList()
    }

    fun saveVideoProgress(video: VideoItem, positionMs: Long, durationMs: Long) {
        viewModelScope.launch {
            musicRepo.saveVideoProgress(video, positionMs, durationMs)
        }
    }

    fun clearVideoHistory() {
        viewModelScope.launch {
            musicRepo.clearVideoHistory()
            showMessage("Video watch history cleared")
        }
    }

    fun buildVideoShareIntent(video: VideoItem): Intent = musicRepo.buildVideoShareIntent(video)

    fun loadTrendingVideosIfNeeded() {
        if (_onlineVideoTrendingState.value is AsyncLoadState.Idle) {
            loadTrendingVideos()
        }
    }

    fun loadTrendingVideos() {
        viewModelScope.launch {
            _onlineVideoTrendingState.value = AsyncLoadState.Loading
            onlineVideoRepo.fetchTrendingVideos()
                .onSuccess { _onlineVideoTrendingState.value = AsyncLoadState.Success(it) }
                .onFailure { _onlineVideoTrendingState.value = AsyncLoadState.Error(it.message ?: "Unable to load online videos") }
        }
    }

    fun searchOnlineVideos(query: String) {
        viewModelScope.launch {
            _onlineVideoSearchState.value = AsyncLoadState.Loading
            onlineVideoRepo.searchOnlineVideos(query)
                .onSuccess { _onlineVideoSearchState.value = AsyncLoadState.Success(it) }
                .onFailure { _onlineVideoSearchState.value = AsyncLoadState.Error(it.message ?: "Video search failed") }
        }
    }

    fun openVideoDownloadSheet(video: VideoItem) {
        if (!video.isOnline) {
            showMessage("This video is already saved on your device")
            return
        }
        viewModelScope.launch {
            _videoDownloadState.value = VideoDownloadUiState(video = video, isLoadingOptions = true)
            onlineVideoRepo.fetchDownloadOptions(video)
                .onSuccess { options ->
                    _videoDownloadState.value = VideoDownloadUiState(
                        video = video,
                        isLoadingOptions = false,
                        options = options
                    )
                }
                .onFailure { err ->
                    _videoDownloadState.value = VideoDownloadUiState(
                        video = video,
                        isLoadingOptions = false,
                        error = err.message ?: "Could not fetch downloadable formats"
                    )
                }
        }
    }

    fun startVideoDownload(option: VideoDownloadOption) {
        val current = _videoDownloadState.value ?: return
        if (current.isDownloading) return
        viewModelScope.launch {
            _videoDownloadState.value = current.copy(
                isDownloading = true,
                progress = 0f,
                activeOptionLabel = option.label,
                error = null
            )
            onlineVideoRepo.downloadMediaWithProgress(
                context = getApplication(),
                video = current.video,
                option = option,
                onProgress = { pct ->
                    _videoDownloadState.value = _videoDownloadState.value?.copy(progress = pct)
                }
            ).onSuccess { msg ->
                _videoDownloadState.value = null
                showMessage(msg)
                if (option.isAudioOnly) scanDeviceLibrary() else scanDeviceVideos()
            }.onFailure { err ->
                _videoDownloadState.value = _videoDownloadState.value?.copy(
                    isDownloading = false,
                    error = err.message ?: "Download failed"
                )
                showMessage(err.message ?: "Download failed")
            }
        }
    }

    fun dismissVideoDownloadSheet() {
        if (_videoDownloadState.value?.isDownloading == true) {
            showMessage("Download running in background...")
        }
        _videoDownloadState.value = null
    }

    fun playTracks(tracks: List<Track>, startIndex: Int = 0) {
        playerController.playQueue(tracks, startIndex)
    }

    fun playSingleTrack(track: Track) {
        playerController.playQueue(listOf(track), 0)
    }

    fun addToQueueNext(track: Track) {
        playerController.addToQueueNext(track)
        showMessage("Added \"${track.title}\" to play next")
    }

    fun playFromQueue(index: Int) = playerController.playFromQueueIndex(index)
    fun removeFromQueue(index: Int) = playerController.removeFromQueue(index)
    fun togglePlayPause() = playerController.togglePlayPause()
    fun skipNext() = playerController.skipNext()
    fun skipPrevious() = playerController.skipPrevious()
    fun seekTo(ms: Long) = playerController.seekTo(ms)
    fun toggleShuffle() {
        val next = !playbackState.value.shuffleEnabled
        PlaybackStateHolder.update { it.copy(shuffleEnabled = next) }
        viewModelScope.launch { prefsRepo.setShuffleEnabled(next) }
        playerController.setShuffleEnabled(next)
        showMessage(if (next) "Shuffle On" else "Shuffle Off")
    }

    fun cycleRepeatMode() {
        val next = when (playbackState.value.repeatMode) {
            RepeatModeState.OFF -> RepeatModeState.ALL
            RepeatModeState.ALL -> RepeatModeState.ONE
            RepeatModeState.ONE -> RepeatModeState.OFF
        }
        PlaybackStateHolder.update { it.copy(repeatMode = next) }
        viewModelScope.launch { prefsRepo.setRepeatMode(next) }
        playerController.setRepeatMode(next)
        showMessage(
            when (next) {
                RepeatModeState.OFF -> "Repeat Off"
                RepeatModeState.ALL -> "Repeat All"
                RepeatModeState.ONE -> "Repeat One"
            }
        )
    }

    fun setSleepTimer(minutes: Int) {
        playerController.setSleepTimer(minutes)
        viewModelScope.launch { prefsRepo.setSleepTimerPresetMinutes(minutes) }
        val msg = when {
            minutes == -1 -> "Sleep timer: stop after current song"
            minutes > 0 -> "Sleep timer set for $minutes min"
            else -> "Sleep timer off"
        }
        showMessage(msg)
    }

    fun previewFloatingOverlay() {
        val ctx = getApplication<Application>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(ctx)) {
            showMessage("Enable floating overlay access first")
            return
        }
        if (playbackState.value.currentTrack == null) {
            showMessage("Play a song first to preview Dynamic Island")
            return
        }
        playerController.previewFloatingOverlay()
    }

    fun toggleFavorite(track: Track) {
        viewModelScope.launch {
            val isFav = musicRepo.toggleFavorite(track)
            showMessage(if (isFav) "Added to Favourites" else "Removed from Favourites")
        }
    }

    fun createPlaylist(name: String, initialTrack: Track? = null) {
        viewModelScope.launch {
            val id = musicRepo.createPlaylist(name)
            if (initialTrack != null) {
                musicRepo.addTrackToPlaylist(id, initialTrack.id)
            }
            showMessage("Playlist \"$name\" created")
        }
    }

    fun addTrackToPlaylist(playlistId: Long, track: Track) {
        viewModelScope.launch {
            musicRepo.addTrackToPlaylist(playlistId, track.id)
            showMessage("Added \"${track.title}\" to playlist")
        }
    }

    fun removeTrackFromPlaylist(playlistId: Long, track: Track) {
        viewModelScope.launch {
            musicRepo.removeTrackFromPlaylist(playlistId, track.id)
            showMessage("Removed \"${track.title}\" from playlist")
        }
    }

    fun importPlaylistFromQrPayload(rawQr: String) {
        viewModelScope.launch {
            runCatching {
                val trimmed = rawQr.trim()
                val localList = localTracks.value
                val (name, matchedIds) = if (trimmed.startsWith("SHUJAL_PLAYLIST|")) {
                    val parts = trimmed.split("|", limit = 3)
                    val plName = parts.getOrNull(1)?.ifBlank { "Shared Playlist" } ?: "Shared Playlist"
                    val titles = parts.getOrNull(2)?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()
                    val ids = titles.mapNotNull { title ->
                        localList.firstOrNull { it.title.equals(title, ignoreCase = true) }
                            ?: localList.firstOrNull { it.title.contains(title, ignoreCase = true) }
                    }.map { it.id }
                    plName to ids
                } else {
                    val obj = JSONObject(trimmed)
                    val plName = obj.optString("playlist").ifBlank {
                        obj.optString("name").ifBlank { "Shared Playlist" }
                    }
                    val tracksArr = obj.optJSONArray("tracks") ?: error("QR has no playlist tracks")
                    val ids = mutableListOf<String>()
                    for (i in 0 until tracksArr.length()) {
                        val item = tracksArr.optJSONObject(i) ?: continue
                        val tTitle = item.optString("title").trim()
                        val tArtist = item.optString("artist").trim()
                        val match = localList.firstOrNull {
                            it.title.equals(tTitle, ignoreCase = true) &&
                                (tArtist.isBlank() || it.artist.equals(tArtist, ignoreCase = true))
                        } ?: localList.firstOrNull { it.title.contains(tTitle, ignoreCase = true) }
                        if (match != null) ids += match.id
                    }
                    plName to ids
                }
                val pid = musicRepo.createPlaylist(name)
                matchedIds.distinct().forEach { tid -> musicRepo.addTrackToPlaylist(pid, tid) }
                showMessage("Imported playlist \"$name\" (${matchedIds.distinct().size} matched song(s))")
            }.onFailure {
                showMessage("Invalid Shujal playlist QR code")
            }
        }
    }

    fun deletePlaylist(playlist: PlaylistEntity) {
        viewModelScope.launch {
            musicRepo.deletePlaylistSoft(playlist)
            showMessage("Moved \"${playlist.name}\" to Recently Deleted")
        }
    }

    fun restorePlaylist(deleted: RecentlyDeletedPlaylistEntity) {
        viewModelScope.launch {
            musicRepo.restorePlaylist(deleted)
            showMessage("Restored \"${deleted.originalName}\"")
        }
    }

    fun permanentlyDeletePlaylist(id: Long) {
        viewModelScope.launch { musicRepo.permanentlyDeleteArchivedPlaylist(id) }
    }

    fun updateTrackTags(track: Track, title: String, artist: String, album: String, genre: String) {
        viewModelScope.launch {
            musicRepo.updateTrackTags(track, title, artist, album, genre)
            showMessage("Track metadata updated")
        }
    }

    fun excludeFolder(path: String) {
        viewModelScope.launch {
            musicRepo.excludeFolder(path)
            scanDeviceLibrary()
            showMessage("Excluded folder from scan")
        }
    }

    fun includeFolder(path: String) {
        viewModelScope.launch {
            musicRepo.includeFolder(path)
            scanDeviceLibrary()
        }
    }

    fun detectDuplicates(): List<List<Track>> = musicRepo.detectDuplicates(localTracks.value)

    fun openAndPlayExternalUri(uri: Uri) {
        viewModelScope.launch {
            val track = musicRepo.extractExternalTrack(uri)
            playSingleTrack(track)
        }
    }

    fun buildShareIntent(tracks: List<Track>): Intent? = scanner.buildShareIntent(tracks)

    fun createDeleteRequestIntent(tracks: List<Track>): PendingIntent? =
        scanner.createDeleteRequestIntent(tracks)

    fun deleteTracksLegacyOrRefresh(tracks: List<Track>) {
        viewModelScope.launch {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                val count = scanner.deleteTracksLegacy(tracks)
                showMessage("Deleted $count song(s)")
            } else {
                showMessage("Deleted ${tracks.size} song(s)")
            }
            val deletedIds = tracks.map { it.id }.toSet()
            _rawLocalTracks.value = _rawLocalTracks.value.filterNot { it.id in deletedIds }
            scanDeviceLibrary()
        }
    }

    fun canWriteSystemSettings(): Boolean = musicRepo.canWriteSystemSettings()

    fun setAsRingtone(track: Track) {
        val result = musicRepo.setAsRingtone(track)
        showMessage(result.getOrElse { it.message ?: "Failed to set ringtone" })
    }

    fun loadTrendingIfNeeded() {
        if (_trendingState.value is AsyncLoadState.Idle) {
            loadTrending()
        }
    }

    fun loadTrending() {
        viewModelScope.launch {
            _trendingState.value = AsyncLoadState.Loading
            val clientId = preferences.first().jamendoClientId
            onlineRepo.fetchTrendingTracks(clientId)
                .onSuccess { _trendingState.value = AsyncLoadState.Success(it) }
                .onFailure { _trendingState.value = AsyncLoadState.Error(it.message ?: "Unable to load trending") }
        }
    }

    fun searchOnline(query: String) {
        viewModelScope.launch {
            musicRepo.saveSearchQuery(query)
            _onlineSearchState.value = AsyncLoadState.Loading
            val clientId = preferences.first().jamendoClientId
            onlineRepo.searchOnlineMusic(query, clientId)
                .onSuccess { _onlineSearchState.value = AsyncLoadState.Success(it) }
                .onFailure { _onlineSearchState.value = AsyncLoadState.Error(it.message ?: "Online search failed") }
        }
    }

    fun downloadOnlineTrack(track: Track) {
        viewModelScope.launch {
            showMessage("Downloading \"${track.title}\"...")
            onlineRepo.downloadTrackOffline(getApplication(), track)
                .onSuccess { msg ->
                    showMessage(msg)
                    scanDeviceLibrary()
                }
                .onFailure { err ->
                    showMessage(err.message ?: "Download failed")
                }
        }
    }

    fun loadLyricsForTrack(track: Track, forceRefresh: Boolean = false) {
        viewModelScope.launch {
            _lyricsState.value = AsyncLoadState.Loading
            musicRepo.getOrFetchLyrics(
                track = track,
                sourceMode = _lyricsSourceMode.value,
                forceRefresh = forceRefresh
            )
                .onSuccess { _lyricsState.value = AsyncLoadState.Success(it) }
                .onFailure { _lyricsState.value = AsyncLoadState.Error(it.message ?: "Lyrics unavailable") }
        }
    }

    fun setLyricsSourceMode(mode: LyricsSourceMode, track: Track?) {
        _lyricsSourceMode.value = mode
        if (track != null) {
            loadLyricsForTrack(track, forceRefresh = false)
        }
    }

    fun saveManualLyrics(track: Track, text: String) {
        viewModelScope.launch {
            musicRepo.saveManualLyrics(track, text)
            loadLyricsForTrack(track)
            showMessage("Lyrics saved offline")
        }
    }

    fun importLrcFile(track: Track, uri: Uri) {
        viewModelScope.launch {
            musicRepo.importLrcFromUri(track, uri)
                .onSuccess { data ->
                    _lyricsState.value = AsyncLoadState.Success(data)
                    showMessage(
                        if (data.syncedLines.isNotEmpty()) "Synced LRC loaded (${data.syncedLines.size} lines)"
                        else "Lyrics file loaded"
                    )
                }
                .onFailure {
                    showMessage(it.message ?: "Failed to load LRC file")
                }
        }
    }

    fun markOnboardingPermissionsDone() = viewModelScope.launch {
        prefsRepo.setOnboardingPermissionsDone(true)
    }

    fun checkForAppUpdate(userInitiated: Boolean = true) {
        if (_isCheckingUpdate.value) return
        viewModelScope.launch {
            _isCheckingUpdate.value = true
            updateChecker.checkForUpdate()
                .onSuccess { info ->
                    if (info != null) {
                        _availableUpdate.value = info
                    } else if (userInitiated) {
                        if (BuildConfig.GITHUB_REPO.isBlank()) {
                            showMessage("Push to GitHub & install the GitHub Actions APK to enable automatic updates")
                        } else {
                            showMessage("Shujal Music v${BuildConfig.VERSION_NAME} is up to date!")
                        }
                    }
                }
                .onFailure {
                    if (userInitiated) {
                        showMessage("Could not check for updates right now")
                    }
                }
            _isCheckingUpdate.value = false
        }
    }

    fun dismissUpdateDialog() {
        _availableUpdate.value = null
    }

    fun selectTheme(themeId: String) = viewModelScope.launch {
        prefsRepo.setTheme(themeId)
        if (themeId == "amoled_black") {
            prefsRepo.setAppearanceMode(ThemeAppearanceMode.DARK)
        }
    }
    fun setAppearanceMode(mode: ThemeAppearanceMode) = viewModelScope.launch { prefsRepo.setAppearanceMode(mode) }
    fun setCustomAccent(argb: Long?) = viewModelScope.launch { prefsRepo.setCustomAccent(argb) }
    fun setCustomPlayerBackground(uri: String) = viewModelScope.launch {
        prefsRepo.setCustomPlayerBackgroundUri(uri)
        showMessage(if (uri.isBlank()) "Reset player background to theme aurora" else "Custom player background applied")
    }
    fun setCustomAppIcon(iconId: String) = viewModelScope.launch {
        val ctx = getApplication<Application>()
        val pm = ctx.packageManager
        val pkg = ctx.packageName
        val aliases = mapOf(
            "default" to "$pkg.LauncherDefault",
            "gold" to "$pkg.LauncherGold",
            "wave" to "$pkg.LauncherWave"
        )
        val targetId = if (iconId in aliases) iconId else "default"
        aliases.forEach { (key, className) ->
            val state = if (key == targetId) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            runCatching {
                pm.setComponentEnabledSetting(
                    ComponentName(pkg, className),
                    state,
                    PackageManager.DONT_KILL_APP
                )
            }
        }
        prefsRepo.setCustomAppIconId(targetId)
        showMessage("App icon updated (launcher may refresh in a few seconds)")
    }

    fun activateProCode(rawCode: String): Pair<Boolean, String> {
        val reqId = proEntitlement.value.requestId.ifBlank { _deviceRequestId.value }
        val now = System.currentTimeMillis()
        val lastSeen = preferences.value.proLastClockMs
        return when (val res = ProLicenseManager.verifyUnlockCode(
            code = rawCode,
            requestId = reqId,
            nowMs = now,
            lastSeenClockMs = lastSeen
        )) {
            is ProVerificationResult.ValidLifetime -> {
                viewModelScope.launch { prefsRepo.saveProUnlockCode(res.normalizedCode, now) }
                AdMobManager.isProUser = true
                showMessage("Lifetime Pro activated! Enjoy ad-free Shujal Music 👑")
                true to "Lifetime Pro Unlocked Forever! All Pro tools & ad-free mode are active."
            }
            is ProVerificationResult.ValidMonthly -> {
                viewModelScope.launch { prefsRepo.saveProUnlockCode(res.normalizedCode, now) }
                AdMobManager.isProUser = true
                showMessage("Monthly Pro activated (${res.daysRemaining} days) 👑")
                true to "Monthly Pro Active (${res.daysRemaining} days remaining)! Enjoy ad-free mode."
            }
            is ProVerificationResult.Expired -> false to res.message
            is ProVerificationResult.Invalid -> false to res.message
        }
    }

    fun setShakeToSkip(enabled: Boolean) = viewModelScope.launch {
        prefsRepo.setShakeToSkip(enabled)
        showMessage(if (enabled) "Shake to change song enabled" else "Shake to change song off")
    }

    fun setPrivateVaultPinHash(hash: String) = viewModelScope.launch {
        prefsRepo.setPrivateVaultPinHash(hash)
    }

    fun setPlaylistCover(playlistId: Long, coverUri: String) = viewModelScope.launch {
        val currentJson = preferences.value.customPlaylistCoversJson
        val obj = runCatching { JSONObject(currentJson) }.getOrElse { JSONObject() }
        obj.put(playlistId.toString(), coverUri)
        prefsRepo.setCustomPlaylistCoversJson(obj.toString())
        showMessage("Custom playlist cover updated")
    }

    fun decodePlaylistCovers(json: String): Map<Long, String> {
        val map = mutableMapOf<Long, String>()
        runCatching {
            val obj = JSONObject(json)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val id = k.toLongOrNull() ?: continue
                val value = obj.optString(k)
                if (value.isNotBlank()) map[id] = value
            }
        }
        return map
    }
    fun setDynamicIslandOverlay(enabled: Boolean) = viewModelScope.launch { prefsRepo.setDynamicIslandOverlay(enabled) }
    fun setDynamicIslandInApp(enabled: Boolean) = viewModelScope.launch { prefsRepo.setDynamicIslandInApp(enabled) }
    fun setDynamicIslandStyle(style: DynamicIslandStyle) {
        PlaybackStateHolder.update { it.copy(islandStyle = style) }
        viewModelScope.launch { prefsRepo.setDynamicIslandStyle(style) }
    }
    fun setDynamicIslandAlwaysExtended(alwaysExtended: Boolean) {
        PlaybackStateHolder.update { it.copy(islandAlwaysExtended = alwaysExtended) }
        viewModelScope.launch { prefsRepo.setDynamicIslandAlwaysExtended(alwaysExtended) }
    }
    fun setDynamicIslandAutoMinimizeBubble(enabled: Boolean) {
        PlaybackStateHolder.update { it.copy(islandAutoMinimizeBubble = enabled) }
        viewModelScope.launch { prefsRepo.setDynamicIslandAutoMinimizeBubble(enabled) }
    }
    fun setRingLightEnabled(enabled: Boolean) {
        PlaybackStateHolder.update { it.copy(ringLightEnabled = enabled) }
        viewModelScope.launch { prefsRepo.setRingLightEnabled(enabled) }
    }
    fun updateRingLightGeometry(
        xFraction: Float? = null,
        yDp: Float? = null,
        sizeDp: Float? = null,
        thicknessDp: Float? = null
    ) {
        PlaybackStateHolder.update { cur ->
            cur.copy(
                ringLightXFraction = (xFraction ?: cur.ringLightXFraction).coerceIn(0.05f, 0.95f),
                ringLightYDp = (yDp ?: cur.ringLightYDp).coerceIn(-12f, 160f),
                ringLightSizeDp = (sizeDp ?: cur.ringLightSizeDp).coerceIn(22f, 96f),
                ringLightThicknessDp = (thicknessDp ?: cur.ringLightThicknessDp).coerceIn(1.5f, 9f)
            )
        }
        viewModelScope.launch {
            prefsRepo.updateRingLightGeometry(
                xFraction = xFraction,
                yDp = yDp,
                sizeDp = sizeDp,
                thicknessDp = thicknessDp
            )
        }
    }
    fun resetRingLightPosition() {
        PlaybackStateHolder.update { cur ->
            cur.copy(
                ringLightXFraction = 0.5f,
                ringLightYDp = 10f,
                ringLightSizeDp = 42f,
                ringLightThicknessDp = 3.5f
            )
        }
        viewModelScope.launch {
            prefsRepo.updateRingLightGeometry(0.5f, 10f, 42f, 3.5f)
            showMessage("Ring Light reset to camera center")
        }
    }
    fun setRingLightTheme(theme: RingLightTheme) {
        PlaybackStateHolder.update { it.copy(ringLightTheme = theme) }
        viewModelScope.launch { prefsRepo.setRingLightTheme(theme) }
    }
    fun updateRingLightActions(
        tap: RingLightAction? = null,
        swipeLeft: RingLightAction? = null,
        swipeRight: RingLightAction? = null,
        swipeUp: RingLightAction? = null,
        swipeDown: RingLightAction? = null
    ) {
        PlaybackStateHolder.update { cur ->
            cur.copy(
                ringLightTapAction = tap ?: cur.ringLightTapAction,
                ringLightSwipeLeftAction = swipeLeft ?: cur.ringLightSwipeLeftAction,
                ringLightSwipeRightAction = swipeRight ?: cur.ringLightSwipeRightAction,
                ringLightSwipeUpAction = swipeUp ?: cur.ringLightSwipeUpAction,
                ringLightSwipeDownAction = swipeDown ?: cur.ringLightSwipeDownAction
            )
        }
        viewModelScope.launch {
            prefsRepo.updateRingLightActions(
                tap = tap,
                swipeLeft = swipeLeft,
                swipeRight = swipeRight,
                swipeUp = swipeUp,
                swipeDown = swipeDown
            )
        }
    }
    fun setGesturesEnabled(enabled: Boolean) = viewModelScope.launch { prefsRepo.setGesturesEnabled(enabled) }
    fun setLockScreenControls(enabled: Boolean) = viewModelScope.launch { prefsRepo.setLockScreenControls(enabled) }

    fun saveApiCredentials(jamendoId: String, customEndpoint: String) = viewModelScope.launch {
        prefsRepo.setApiCredentials(jamendoId, customEndpoint)
        showMessage("API settings saved")
    }

    fun updateAudioEngine(
        balance: Float? = null,
        speed: Float? = null,
        pitch: Float? = null,
        gapless: Boolean? = null,
        crossfadeSec: Int? = null,
        normalization: Boolean? = null,
        fadePlayPause: Boolean? = null
    ) {
        viewModelScope.launch {
            prefsRepo.updateAudioSettings(
                balance = balance,
                speed = speed,
                pitch = pitch,
                gapless = gapless,
                crossfadeSec = crossfadeSec,
                normalization = normalization,
                fadePlayPause = fadePlayPause
            )
        }
    }

    fun updateEqualizer(
        enabled: Boolean? = null,
        preset: EqPreset? = null,
        bandsDb: List<Float>? = null,
        bassBoostStrength: Int? = null,
        virtualizerStrength: Int? = null
    ) {
        viewModelScope.launch {
            prefsRepo.updateEqualizerSettings(
                enabled = enabled,
                preset = preset,
                bandsDb = bandsDb,
                bassBoostStrength = bassBoostStrength,
                virtualizerStrength = virtualizerStrength
            )
        }
    }

    fun clearSearchHistory() = viewModelScope.launch { musicRepo.clearSearchHistory() }
    fun clearListeningHistory() = viewModelScope.launch { musicRepo.clearListeningHistory() }

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            val res = musicRepo.exportBackupToUri(
                uri = uri,
                playlists = playlists.value,
                refs = playlistTrackRefs.value,
                stats = trackStats.value,
                excluded = excludedFolders.value
            )
            showMessage(res.getOrElse { it.message ?: "Export failed" })
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            val res = musicRepo.importBackupFromUri(uri)
            showMessage(res.getOrElse { it.message ?: "Import failed" })
        }
    }

    fun exportPlaylistM3u(uri: Uri, playlist: PlaylistEntity) {
        viewModelScope.launch {
            val ids = playlistTrackRefs.value.filter { it.playlistId == playlist.id }.map { it.trackId }.toSet()
            val tracks = localTracks.value.filter { it.id in ids }
            val res = musicRepo.exportPlaylistM3u(uri, playlist.name, tracks)
            showMessage(res.getOrElse { it.message ?: "M3U export failed" })
        }
    }

    fun showMessage(msg: String) {
        _statusBanner.value = msg
    }

    fun clearMessage() {
        _statusBanner.value = null
    }

    override fun onCleared() {
        runCatching {
            val cr = getApplication<Application>().contentResolver
            cr.unregisterContentObserver(audioMediaObserver)
            cr.unregisterContentObserver(videoMediaObserver)
        }
        playerController.release()
        super.onCleared()
    }
}
