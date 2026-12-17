package com.example

import android.app.PictureInPictureParams
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.player.PlaybackStateHolder
import com.example.ui.ShujalMusicRoot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        val openNowPlaying = intent?.getBooleanExtra("open_now_playing", false) == true
        setContent {
            ShujalMusicRoot(openNowPlayingOnLaunch = openNowPlaying)
        }
    }

    override fun onStart() {
        super.onStart()
        PlaybackStateHolder.setAppForeground(true)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            PlaybackStateHolder.isVideoPlayingForPip &&
            PlaybackStateHolder.isProActive &&
            !isInPictureInPictureMode
        ) {
            runCatching {
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                    .build()
                enterPictureInPictureMode(params)
            }
        }
    }

    override fun onStop() {
        super.onStop()
        PlaybackStateHolder.setAppForeground(false)
    }
}
