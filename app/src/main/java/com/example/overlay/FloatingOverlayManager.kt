package com.example.overlay

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.media.AudioManager
import android.os.Build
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
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import com.example.MainActivity
import com.example.model.RingLightAction
import com.example.player.PlaybackSnapshot
import com.example.player.PlaybackStateHolder
import com.example.ui.components.CameraRingLightGraphic
import com.example.ui.components.DynamicIslandCapsule
import com.example.ui.components.RingLightHardwareHelper
import com.example.ui.components.RingLightSongPopup
import com.example.ui.theme.ShujalMusicTheme
import kotlin.math.roundToInt

/**
 * Self-contained Compose WindowManager overlay controller hosted directly inside
 * the foreground MusicPlaybackService. Running overlays inside the active MediaSessionService
 * avoids Android 12+ BackgroundServiceStartNotAllowedException completely and prevents
 * overlap between the Dynamic Island capsule and Camera Ring Light.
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

    private var islandView: ComposeView? = null
    private var islandParams: WindowManager.LayoutParams? = null
    private var islandManuallyDragged = false

    private var ringView: ComposeView? = null
    private var ringParams: WindowManager.LayoutParams? = null

    private var ringPopupView: ComposeView? = null
    private var ringPopupParams: WindowManager.LayoutParams? = null
    private var showRingSongPopup by mutableStateOf(false)

    private var initialized = false
    private var destroyed = false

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
            removeAllWindows()
            return
        }

        val shouldShowIsland = (forcePreviewIsland || (!snap.isAppInForeground && snap.overlayEnabled)) &&
            snap.currentTrack != null &&
            (forcePreviewIsland || snap.overlayDismissedForTrackId != snap.currentTrack.id)

        val shouldShowRing = !snap.isAppInForeground && snap.ringLightEnabled

        if (shouldShowIsland || shouldShowRing) {
            ensureLifecycleStarted()
        }

        if (shouldShowIsland) {
            ensureOrUpdateIslandWindow(snap)
        } else {
            removeIslandWindow()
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
                ShujalMusicTheme(darkTheme = true) {
                    val snapshot by PlaybackStateHolder.state.collectAsStateWithLifecycle()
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
                            onPlayPause = onPlayPause,
                            onNext = onNext,
                            onPrevious = onPrevious,
                            onOpenPlayer = { openMainPlayer() },
                            onDismiss = {
                                PlaybackStateHolder.dismissOverlayForCurrentTrack()
                                removeIslandWindow()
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
                ShujalMusicTheme(darkTheme = true) {
                    val snapshot by PlaybackStateHolder.state.collectAsStateWithLifecycle()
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
                ShujalMusicTheme(darkTheme = true) {
                    val snapshot by PlaybackStateHolder.state.collectAsStateWithLifecycle()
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
        removeRingPopupWindow()
        removeRingWindow()
    }

    fun destroy() {
        destroyed = true
        removeAllWindows()
        if (initialized && lifecycleRegistry.currentState != Lifecycle.State.DESTROYED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
    }

    companion object {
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
