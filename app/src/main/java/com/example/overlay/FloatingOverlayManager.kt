package com.example.overlay

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.MainActivity
import com.example.model.RingLightAction
import com.example.player.PlaybackSnapshot
import com.example.player.PlaybackStateHolder
import com.example.ui.components.CameraRingLightGraphic
import com.example.ui.components.DynamicIslandBubble
import com.example.ui.components.DynamicIslandCapsule
import com.example.ui.components.RingLightHardwareHelper
import com.example.ui.components.RingLightSongPopup
import com.example.ui.theme.ShujalMusicTheme
import kotlin.math.roundToInt

/**
 * Self-contained Compose WindowManager overlay controller hosted directly inside
 * the foreground MusicPlaybackService. Supports auto-minimizing the Dynamic Island
 * into a movable floating circle bubble after a few seconds, and popping back open
 * when tapped.
 */
class FloatingOverlayManager(
    private val context: Context,
    private val onPlayPause: () -> Unit,
    private val onNext: () -> Unit,
    private val onPrevious: () -> Unit
) : LifecycleOwner, SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    private val windowManager: WindowManager? =
        context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

    private val mainHandler = Handler(Looper.getMainLooper())

    private var islandView: ComposeView? = null
    private var islandParams: WindowManager.LayoutParams? = null
    private var islandManuallyDragged = false

    private var bubbleView: ComposeView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var savedBubbleX: Int? = null
    private var savedBubbleY: Int? = null

    private var isBubbleMinimized by mutableStateOf(false)
    private var islandStartExpanded by mutableStateOf(false)
    private var lastTrackIdSeen: String? = null
    private var lastPlayingSeen = false
    private var lastForcePreview = false

    private var ringView: ComposeView? = null
    private var ringParams: WindowManager.LayoutParams? = null

    private var ringPopupView: ComposeView? = null
    private var ringPopupParams: WindowManager.LayoutParams? = null
    private var showRingSongPopup by mutableStateOf(false)

    private var initialized = false
    private var destroyed = false

    private val autoMinimizeRunnable = Runnable {
        if (destroyed) return@Runnable
        val snap = PlaybackStateHolder.state.value
        if (snap.islandAutoMinimizeBubble &&
            !snap.isAppInForeground &&
            snap.overlayEnabled &&
            snap.currentTrack != null
        ) {
            isBubbleMinimized = true
            islandStartExpanded = false
            reconcile(snap, forcePreviewIsland = false)
        }
    }

    private fun scheduleAutoMinimize(delayMs: Long = AUTO_MINIMIZE_DELAY_MS) {
        mainHandler.removeCallbacks(autoMinimizeRunnable)
        val snap = PlaybackStateHolder.state.value
        if (snap.islandAutoMinimizeBubble && snap.isPlaying && !lastForcePreview) {
            mainHandler.postDelayed(autoMinimizeRunnable, delayMs)
        }
    }

    private fun cancelAutoMinimize() {
        mainHandler.removeCallbacks(autoMinimizeRunnable)
    }

    private fun ensureLifecycleStarted() {
        if (destroyed) return
        if (!initialized) {
            savedStateRegistryController.performAttach()
            savedStateRegistryController.performRestore(null)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            initialized = true
        }
        if (lifecycleRegistry.currentState != Lifecycle.State.RESUMED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
    }

    private fun overlayWindowType(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    } else {
        @Suppress("DEPRECATION")
        WindowManager.LayoutParams.TYPE_PHONE
    }

    fun reconcile(snap: PlaybackSnapshot, forcePreviewIsland: Boolean = false) {
        if (destroyed) return
        val canDraw = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
        if (!canDraw) {
            cancelAutoMinimize()
            removeAllWindows()
            return
        }

        lastForcePreview = forcePreviewIsland
        val currentId = snap.currentTrack?.id
        val trackChanged = currentId != null && currentId != lastTrackIdSeen
        val resumedPlayback = !lastPlayingSeen && snap.isPlaying

        if (trackChanged || resumedPlayback || forcePreviewIsland) {
            isBubbleMinimized = false
            islandStartExpanded = false
            if (snap.islandAutoMinimizeBubble && snap.isPlaying && !forcePreviewIsland) {
                scheduleAutoMinimize(AUTO_MINIMIZE_DELAY_MS)
            } else {
                cancelAutoMinimize()
            }
        }
        if (!snap.islandAutoMinimizeBubble) {
            isBubbleMinimized = false
            cancelAutoMinimize()
        }
        lastTrackIdSeen = currentId
        lastPlayingSeen = snap.isPlaying

        val overlayActive = (forcePreviewIsland || (!snap.isAppInForeground && snap.overlayEnabled)) &&
            snap.currentTrack != null &&
            (forcePreviewIsland || snap.overlayDismissedForTrackId != snap.currentTrack.id)

        val shouldShowIsland = overlayActive && (!isBubbleMinimized || forcePreviewIsland || !snap.islandAutoMinimizeBubble)
        val shouldShowBubble = overlayActive && !forcePreviewIsland && snap.islandAutoMinimizeBubble && isBubbleMinimized
        val shouldShowRing = !snap.isAppInForeground && snap.ringLightEnabled

        if (shouldShowIsland || shouldShowBubble || shouldShowRing) {
            ensureLifecycleStarted()
        }

        if (shouldShowIsland) {
            removeBubbleWindow()
            ensureOrUpdateIslandWindow(snap)
        } else {
            removeIslandWindow()
        }

        if (shouldShowBubble) {
            ensureOrUpdateBubbleWindow(snap)
        } else {
            removeBubbleWindow()
        }

        if (!overlayActive) {
            cancelAutoMinimize()
        }

        if (shouldShowRing) {
            ensureOrUpdateRingWindow(snap)
        } else {
            showRingSongPopup = false
            removeRingPopupWindow()
            removeRingWindow()
        }
    }

    private fun ensureOrUpdateIslandWindow(snap: PlaybackSnapshot) {
        val density = context.resources.displayMetrics.density
        val safeTopDp = computeSafeIslandTopDp(
            ringLightEnabled = snap.ringLightEnabled && !snap.isAppInForeground,
            ringLightYDp = snap.ringLightYDp,
            ringLightSizeDp = snap.ringLightSizeDp
        )
        val targetY = (safeTopDp * density).roundToInt()

        val existing = islandView
        val existingParams = islandParams
        if (existing != null && existingParams != null) {
            if (!islandManuallyDragged && existingParams.y != targetY) {
                existingParams.y = targetY
                runCatching { windowManager?.updateViewLayout(existing, existingParams) }
            }
            return
        }

        islandManuallyDragged = false
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = targetY
        }
        islandParams = params

        val view = ComposeView(context).apply {
            setViewTreeLifecycleOwner(this@FloatingOverlayManager)
            setViewTreeSavedStateRegistryOwner(this@FloatingOverlayManager)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                val snapshot by PlaybackStateHolder.state.collectAsStateWithLifecycle()
                ShujalMusicTheme(
                    themeId = snapshot.themeId,
                    appearanceMode = snapshot.appearanceMode,
                    customAccentArgb = snapshot.customAccentArgb
                ) {
                    val track = snapshot.currentTrack
                    if (track != null) {
                        DynamicIslandCapsule(
                            track = track,
                            isPlaying = snapshot.isPlaying,
                            positionMs = snapshot.positionMs,
                            durationMs = snapshot.durationMs,
                            visualizerLevels = snapshot.visualizerLevels,
                            style = snapshot.islandStyle,
                            alwaysExtended = snapshot.islandAlwaysExtended,
                            isFloatingOverlay = true,
                            initialExpanded = islandStartExpanded,
                            onInteraction = {
                                if (snapshot.islandAutoMinimizeBubble && snapshot.isPlaying) {
                                    scheduleAutoMinimize(POPUP_IDLE_MINIMIZE_DELAY_MS)
                                }
                            },
                            onMinimizeToBubble = if (snapshot.islandAutoMinimizeBubble) {
                                {
                                    cancelAutoMinimize()
                                    isBubbleMinimized = true
                                    islandStartExpanded = false
                                    reconcile(PlaybackStateHolder.state.value)
                                }
                            } else null,
                            onPlayPause = onPlayPause,
                            onNext = onNext,
                            onPrevious = onPrevious,
                            onOpenPlayer = { openMainPlayer() },
                            onDismiss = {
                                cancelAutoMinimize()
                                PlaybackStateHolder.dismissOverlayForCurrentTrack()
                                removeIslandWindow()
                                removeBubbleWindow()
                            },
                            onDragDelta = { dx, dy ->
                                islandManuallyDragged = true
                                islandParams?.let { lp ->
                                    lp.x += dx.toInt()
                                    lp.y = (lp.y + dy.toInt()).coerceAtLeast(0)
                                    runCatching { windowManager?.updateViewLayout(this@apply, lp) }
                                }
                            }
                        )
                    }
                }
            }
        }
        islandView = view
        runCatching { windowManager?.addView(view, params) }
    }

    private fun ensureOrUpdateBubbleWindow(snap: PlaybackSnapshot) {
        val existing = bubbleView
        val existingParams = bubbleParams
        if (existing != null && existingParams != null) {
            return
        }

        val dm = context.resources.displayMetrics
        val density = dm.density
        val bubblePx = (50f * density).roundToInt()
        val marginPx = (14f * density).roundToInt()
        val maxX = (dm.widthPixels - bubblePx).coerceAtLeast(0)
        val maxY = (dm.heightPixels - bubblePx - (24f * density).roundToInt()).coerceAtLeast(0)
        val safeTopDp = computeSafeIslandTopDp(
            ringLightEnabled = snap.ringLightEnabled && !snap.isAppInForeground,
            ringLightYDp = snap.ringLightYDp,
            ringLightSizeDp = snap.ringLightSizeDp
        )
        val defaultX = (dm.widthPixels - bubblePx - marginPx).coerceIn(0, maxX)
        val defaultY = ((safeTopDp + 16f) * density).roundToInt().coerceIn(0, maxY)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (savedBubbleX ?: defaultX).coerceIn(0, maxX)
            y = (savedBubbleY ?: defaultY).coerceIn(0, maxY)
        }
        bubbleParams = params

        val view = ComposeView(context).apply {
            setViewTreeLifecycleOwner(this@FloatingOverlayManager)
            setViewTreeSavedStateRegistryOwner(this@FloatingOverlayManager)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                val snapshot by PlaybackStateHolder.state.collectAsStateWithLifecycle()
                ShujalMusicTheme(
                    themeId = snapshot.themeId,
                    appearanceMode = snapshot.appearanceMode,
                    customAccentArgb = snapshot.customAccentArgb
                ) {
                    val track = snapshot.currentTrack
                    if (track != null) {
                        DynamicIslandBubble(
                            track = track,
                            isPlaying = snapshot.isPlaying,
                            visualizerLevels = snapshot.visualizerLevels,
                            style = snapshot.islandStyle,
                            isFloatingOverlay = true,
                            onClick = {
                                isBubbleMinimized = false
                                islandStartExpanded = true
                                val current = PlaybackStateHolder.state.value
                                reconcile(current)
                                scheduleAutoMinimize(POPUP_IDLE_MINIMIZE_DELAY_MS)
                            },
                            onDragDelta = { dx, dy ->
                                bubbleParams?.let { lp ->
                                    lp.x = (lp.x + dx.roundToInt()).coerceIn(0, maxX)
                                    lp.y = (lp.y + dy.roundToInt()).coerceIn(0, maxY)
                                    savedBubbleX = lp.x
                                    savedBubbleY = lp.y
                                    runCatching { windowManager?.updateViewLayout(this@apply, lp) }
                                }
                            }
                        )
                    }
                }
            }
        }
        bubbleView = view
        runCatching { windowManager?.addView(view, params) }
    }

    private fun ensureOrUpdateRingWindow(snap: PlaybackSnapshot) {
        val density = context.resources.displayMetrics.density
        val screenWidthPx = context.resources.displayMetrics.widthPixels
        val touchSizeDp = (snap.ringLightSizeDp + 20f).coerceAtLeast(52f)
        val halfBoxPx = (touchSizeDp * density / 2f)
        val targetX = ((snap.ringLightXFraction * screenWidthPx) - halfBoxPx)
            .coerceIn(0f, (screenWidthPx - halfBoxPx * 2f).coerceAtLeast(0f))
            .roundToInt()
        val targetY = (snap.ringLightYDp * density).roundToInt()

        val existing = ringView
        val existingParams = ringParams
        if (existing != null && existingParams != null) {
            existingParams.x = targetX
            existingParams.y = targetY
            runCatching { windowManager?.updateViewLayout(existing, existingParams) }
            return
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = targetX
            y = targetY
        }
        ringParams = params

        val view = ComposeView(context).apply {
            setViewTreeLifecycleOwner(this@FloatingOverlayManager)
            setViewTreeSavedStateRegistryOwner(this@FloatingOverlayManager)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                val snapshot by PlaybackStateHolder.state.collectAsStateWithLifecycle()
                ShujalMusicTheme(
                    themeId = snapshot.themeId,
                    appearanceMode = snapshot.appearanceMode,
                    customAccentArgb = snapshot.customAccentArgb
                ) {
                    CameraRingLightGraphic(
                        theme = snapshot.ringLightTheme,
                        sizeDp = snapshot.ringLightSizeDp.dp,
                        thicknessDp = snapshot.ringLightThicknessDp.dp,
                        isPlaying = snapshot.isPlaying,
                        visualizerLevel = snapshot.visualizerLevels.firstOrNull() ?: 0.5f,
                        isPositionEditing = false,
                        onTap = { executeRingAction(snapshot.ringLightTapAction, snapshot) },
                        onSwipeLeft = { executeRingAction(snapshot.ringLightSwipeLeftAction, snapshot) },
                        onSwipeRight = { executeRingAction(snapshot.ringLightSwipeRightAction, snapshot) },
                        onSwipeUp = { executeRingAction(snapshot.ringLightSwipeUpAction, snapshot) },
                        onSwipeDown = { executeRingAction(snapshot.ringLightSwipeDownAction, snapshot) }
                    )
                }
            }
        }
        ringView = view
        runCatching { windowManager?.addView(view, params) }
    }

    private fun toggleSongPopupWindow(snap: PlaybackSnapshot) {
        if (showRingSongPopup) {
            showRingSongPopup = false
            removeRingPopupWindow()
            return
        }
        showRingSongPopup = true
        val density = context.resources.displayMetrics.density
        val topMarginPx = ((snap.ringLightYDp + snap.ringLightSizeDp + 18f).coerceAtLeast(64f) * density).toInt()
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = topMarginPx
        }
        ringPopupParams = params

        val view = ComposeView(context).apply {
            setViewTreeLifecycleOwner(this@FloatingOverlayManager)
            setViewTreeSavedStateRegistryOwner(this@FloatingOverlayManager)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                val snapshot by PlaybackStateHolder.state.collectAsStateWithLifecycle()
                ShujalMusicTheme(
                    themeId = snapshot.themeId,
                    appearanceMode = snapshot.appearanceMode,
                    customAccentArgb = snapshot.customAccentArgb
                ) {
                    Box(modifier = Modifier.padding(horizontal = 12.dp)) {
                        RingLightSongPopup(
                            track = snapshot.currentTrack,
                            isPlaying = snapshot.isPlaying,
                            onPlayPause = onPlayPause,
                            onPrevious = onPrevious,
                            onNext = onNext,
                            onOpenPlayer = {
                                showRingSongPopup = false
                                removeRingPopupWindow()
                                openMainPlayer()
                            },
                            onClose = {
                                showRingSongPopup = false
                                removeRingPopupWindow()
                            }
                        )
                    }
                }
            }
        }
        ringPopupView = view
        runCatching { windowManager?.addView(view, params) }
    }

    private fun executeRingAction(action: RingLightAction, snap: PlaybackSnapshot) {
        when (action) {
            RingLightAction.SONG_POPUP -> toggleSongPopupWindow(snap)
            RingLightAction.PLAY_PAUSE -> onPlayPause()
            RingLightAction.NEXT_SONG -> onNext()
            RingLightAction.PREVIOUS_SONG -> onPrevious()
            RingLightAction.VOLUME_UP -> RingLightHardwareHelper.adjustMusicVolume(context, AudioManager.ADJUST_RAISE)
            RingLightAction.VOLUME_DOWN -> RingLightHardwareHelper.adjustMusicVolume(context, AudioManager.ADJUST_LOWER)
            RingLightAction.MUTE_TOGGLE -> RingLightHardwareHelper.toggleMute(context)
            RingLightAction.FLASHLIGHT_TORCH -> RingLightHardwareHelper.toggleCameraTorch(context)
            RingLightAction.OPEN_PLAYER -> openMainPlayer()
            RingLightAction.NONE -> Unit
        }
    }

    private fun openMainPlayer() {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("open_now_playing", true)
        }
        runCatching { context.startActivity(intent) }
    }

    private fun removeIslandWindow() {
        islandView?.let { runCatching { windowManager?.removeView(it) } }
        islandView = null
        islandParams = null
        islandManuallyDragged = false
    }

    private fun removeBubbleWindow() {
        bubbleView?.let { runCatching { windowManager?.removeView(it) } }
        bubbleView = null
        bubbleParams = null
    }

    private fun removeRingWindow() {
        ringView?.let { runCatching { windowManager?.removeView(it) } }
        ringView = null
        ringParams = null
    }

    private fun removeRingPopupWindow() {
        ringPopupView?.let { runCatching { windowManager?.removeView(it) } }
        ringPopupView = null
        ringPopupParams = null
    }

    private fun removeAllWindows() {
        showRingSongPopup = false
        removeIslandWindow()
        removeBubbleWindow()
        removeRingPopupWindow()
        removeRingWindow()
    }

    fun destroy() {
        destroyed = true
        cancelAutoMinimize()
        removeAllWindows()
        if (initialized && lifecycleRegistry.currentState != Lifecycle.State.DESTROYED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
    }

    companion object {
        const val AUTO_MINIMIZE_DELAY_MS = 4000L
        const val POPUP_IDLE_MINIMIZE_DELAY_MS = 6000L

        /**
         * Ensures the Dynamic Island capsule never collides with an active Camera Ring Light.
         */
        fun computeSafeIslandTopDp(
            ringLightEnabled: Boolean,
            ringLightYDp: Float,
            ringLightSizeDp: Float
        ): Float {
            if (!ringLightEnabled) return 14f
            return (ringLightYDp + ringLightSizeDp + 12f).coerceIn(14f, 180f)
        }
    }
}
