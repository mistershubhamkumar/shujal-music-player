package com.example

import com.example.data.local.UserPreferences
import com.example.data.network.OnlineMusicRepository
import com.example.player.PlaybackStateHolder
import com.example.model.Track
import com.example.ui.theme.ThemeCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShujalMusicUnitTest {

    @Test
    fun themeCatalog_containsAtLeast50ThemesAndClassicMist() {
        assertTrue(ThemeCatalog.allThemes.size >= 50)
        assertEquals("classic_mist", ThemeCatalog.findById("classic_mist").id)
        assertEquals("obsidian_glass", ThemeCatalog.findById("obsidian_glass").id)
    }

    @Test
    fun parseLrcLines_parsesSyncedTimestampsCorrectly() {
        val sample = """
            [00:12.50]First line of song
            [01:05.250]Chorus drops now
        """.trimIndent()
        val lines = OnlineMusicRepository.parseLrcLines(sample)
        assertEquals(2, lines.size)
        assertEquals(12_500L, lines[0].timeMs)
        assertEquals("First line of song", lines[0].text)
        assertEquals(65_250L, lines[1].timeMs)
        assertEquals("Chorus drops now", lines[1].text)
    }

    @Test
    fun playbackStateHolder_tracksForegroundAndOverlayDismissal() {
        val track = Track(
            id = "test_1",
            title = "Midnight Drive",
            artist = "Shujal Audio",
            album = "Neon",
            durationMs = 180_000L,
            uri = "content://media/external/audio/media/1"
        )
        PlaybackStateHolder.update {
            it.copy(currentTrack = track, isPlaying = true, isAppInForeground = false)
        }
        assertEquals("test_1", PlaybackStateHolder.state.value.currentTrack?.id)
        PlaybackStateHolder.dismissOverlayForCurrentTrack()
        assertEquals("test_1", PlaybackStateHolder.state.value.overlayDismissedForTrackId)
        PlaybackStateHolder.resetOverlayDismissal()
        assertEquals(null, PlaybackStateHolder.state.value.overlayDismissedForTrackId)
    }

    @Test
    fun parseLrcLines_handlesMultiTimestampAndOffsetTags() {
        val sample = """
            [offset:500]
            [00:10.00][01:00.50]Repeated chorus line
            [00:25]Simple seconds line
        """.trimIndent()
        val lines = OnlineMusicRepository.parseLrcLines(sample)
        assertEquals(3, lines.size)
        assertEquals(10_500L, lines[0].timeMs)
        assertEquals("Repeated chorus line", lines[0].text)
        assertEquals(25_500L, lines[1].timeMs)
        assertEquals("Simple seconds line", lines[1].text)
        assertEquals(61_000L, lines[2].timeMs)
        assertEquals("Repeated chorus line", lines[2].text)
    }

    @Test
    fun userPreferences_defaultsAreCleanForFreeUsers() {
        val prefs = UserPreferences()
        assertEquals("classic_mist", prefs.themeId)
        assertEquals(com.example.model.ThemeAppearanceMode.LIGHT, prefs.appearanceMode)
        assertEquals(0, prefs.crossfadeSeconds)
        assertFalse(prefs.gaplessEnabled)
        assertFalse(prefs.volumeNormalization)
        assertFalse(prefs.dynamicIslandOverlayEnabled)
        assertFalse(prefs.onboardingPermissionsDone)
    }

    @Test
    fun libraryTabs_startWithAllSongsThenOnlineMusic() {
        val tabs = com.example.ui.screens.LibraryTab.entries
        assertEquals(com.example.ui.screens.LibraryTab.SONGS, tabs[0])
        assertEquals(com.example.ui.screens.LibraryTab.ONLINE, tabs[1])
    }

    @Test
    fun onlineSearch_buildsRelatedHindiQueriesAndRanksExactFirst() {
        val related = OnlineMusicRepository.buildRelatedQueries("Tum Hi Ho Song")
        assertTrue(related.any { it.contains("tum hi ho") })

        val t1 = Track("1", "Random Beat", "DJ X", "Mix", durationMs = 180_000, uri = "https://a/1")
        val t2 = Track("2", "Tum Hi Ho Lofi", "Arijit Remix", "Hindi", durationMs = 200_000, uri = "https://a/2")
        val ranked = OnlineMusicRepository.rankAndDeduplicateTracks(listOf(t1, t2), "tum hi ho")
        assertEquals("2", ranked.first().id)
    }

    @Test
    fun dynamicIslandStyle_hasWideCapsuleAndStylishPresets() {
        val styles = com.example.model.DynamicIslandStyle.entries
        assertTrue(styles.size >= 7)
        assertTrue(com.example.model.DynamicIslandStyle.WIDE_CAPSULE in styles)
        assertEquals(com.example.model.DynamicIslandStyle.CLASSIC_PILL, UserPreferences().dynamicIslandStyle)
        assertFalse(UserPreferences().dynamicIslandAlwaysExtended)
        assertTrue(UserPreferences().dynamicIslandAutoMinimizeBubble)
        assertTrue(com.example.player.PlaybackSnapshot().islandAutoMinimizeBubble)
    }

    @Test
    fun cameraRingLight_defaultsAndEnumsAreValid() {
        val prefs = UserPreferences()
        assertFalse(prefs.ringLightEnabled)
        assertEquals(0.5f, prefs.ringLightXFraction, 0.001f)
        assertEquals(com.example.model.RingLightTheme.RAINBOW_FLOW, prefs.ringLightTheme)
        assertEquals(com.example.model.RingLightAction.SONG_POPUP, prefs.ringLightTapAction)
        assertEquals(com.example.model.RingLightAction.PREVIOUS_SONG, prefs.ringLightSwipeLeftAction)
        assertEquals(com.example.model.RingLightAction.NEXT_SONG, prefs.ringLightSwipeRightAction)
        assertEquals(com.example.model.RingLightAction.VOLUME_UP, prefs.ringLightSwipeUpAction)
        assertEquals(com.example.model.RingLightAction.VOLUME_DOWN, prefs.ringLightSwipeDownAction)
        assertTrue(com.example.model.RingLightTheme.entries.size >= 8)
        assertTrue(com.example.model.RingLightAction.entries.size >= 9)
    }

    @Test
    fun adMobManager_exposesValidTestAdUnitIdsByDefault() {
        assertTrue(com.example.ads.AdMobManager.bannerUnitId.startsWith("ca-app-pub-"))
        assertTrue(com.example.ads.AdMobManager.interstitialUnitId.startsWith("ca-app-pub-"))
    }

    @Test
    fun videoItem_formatsResolutionAndFileSizeCorrectly() {
        val uhd = com.example.model.VideoItem(
            id = "v1",
            title = "Concert 4K",
            uri = "content://video/1",
            width = 3840,
            height = 2160,
            sizeBytes = 2L * 1_073_741_824L
        )
        assertEquals("4K UHD", uhd.resolutionLabel)
        assertEquals("2.0 GB", uhd.formattedSize)

        val hd = com.example.model.VideoItem(
            id = "v2",
            title = "Clip HD",
            uri = "https://example.com/clip.mp4",
            width = 1280,
            height = 720,
            sizeBytes = 50L * 1_048_576L,
            isOnline = true
        )
        assertEquals("720p HD", hd.resolutionLabel)
        assertEquals("50.0 MB", hd.formattedSize)
    }

    @Test
    fun onlineVideoRepository_buildsDirectAndYouTubeUrlsCorrectly() {
        val repo = com.example.data.network.OnlineVideoRepository()
        val hls = repo.buildDirectUrlVideo("https://cdn.example.com/live/Hindi_Hits.m3u8?token=1")
        assertEquals("Hindi Hits", hls.title)
        assertEquals("application/x-mpegURL", hls.mimeType)
        assertTrue(hls.isOnline)

        val mp4 = repo.buildDirectUrlVideo("https://cdn.example.com/video.mp4", customTitle = "Custom Song Video")
        assertEquals("Custom Song Video", mp4.title)
        assertEquals("video/mp4", mp4.mimeType)

        val ytWatch = repo.buildDirectUrlVideo("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=RD1")
        assertEquals("dQw4w9WgXcQ", ytWatch.youtubeId)
        assertTrue(ytWatch.isOnline)

        val ytShort = repo.buildDirectUrlVideo("https://youtu.be/AbCdEf12345")
        assertEquals("AbCdEf12345", ytShort.youtubeId)

        val ytShorts = repo.buildDirectUrlVideo("https://youtube.com/shorts/XyZ98765432")
        assertEquals("XyZ98765432", ytShorts.youtubeId)
    }

    @Test
    fun videosSectionTab_containsOfflineOnlineAndSavedTabs() {
        val tabs = com.example.ui.screens.VideosSectionTab.entries
        assertEquals(3, tabs.size)
        assertEquals(com.example.ui.screens.VideosSectionTab.OFFLINE, tabs[0])
        assertEquals(com.example.ui.screens.VideosSectionTab.ONLINE, tabs[1])
        assertEquals(com.example.ui.screens.VideosSectionTab.SAVED, tabs[2])
    }

    @Test
    fun audioProcessor_extractSpectrumBandsRespondsToSilenceAndSignal() {
        val silence = FloatArray(256) { 0f }
        val silentBands = com.example.player.BalanceAndNormalizationAudioProcessor.extractSpectrumBands(
            silence, 256, 44100
        )
        assertEquals(24, silentBands.size)
        assertTrue(silentBands.all { it <= 0.09f })

        // Generate a 440 Hz sine wave at 44.1 kHz
        val tone = FloatArray(256) { i ->
            kotlin.math.sin(2.0 * kotlin.math.PI * 440.0 * i / 44100.0).toFloat() * 0.8f
        }
        val toneBands = com.example.player.BalanceAndNormalizationAudioProcessor.extractSpectrumBands(
            tone, 256, 44100
        )
        assertEquals(24, toneBands.size)
        assertTrue("Expected real signal energy above baseline", toneBands.max() > 0.4f)
    }

    @Test
    fun equalizerPresets_andPreferencesDefaultsAreValid() {
        val prefs = UserPreferences()
        assertFalse(prefs.eqEnabled)
        assertEquals(com.example.model.EqPreset.FLAT, prefs.eqPreset)
        assertEquals(10, prefs.eqBandsDb.size)
        assertEquals(0, prefs.bassBoostStrength)
        assertEquals(0, prefs.virtualizerStrength)
        assertTrue(com.example.model.EqPreset.entries.size >= 10)
        assertTrue(com.example.model.EqPreset.entries.all { it.bandsDb.size == 10 })
        assertTrue(com.example.model.EqPreset.BASS_BOOST.bandsDb[0] > 0f)
    }

    @Test
    fun audioProcessor_tenBandEqBoostsSignalWithoutClippingArtifacts() {
        val processor = com.example.player.BalanceAndNormalizationAudioProcessor()
        processor.configure(
            androidx.media3.common.audio.AudioProcessor.AudioFormat(
                44100,
                2,
                androidx.media3.common.C.ENCODING_PCM_16BIT
            )
        )
        processor.flush()
        processor.updateEqSettings(
            enabled = true,
            bandsDb = listOf(8f, 6f, 2f, 0f, 0f, 0f, 0f, 2f, 4f, 5f)
        )

        val frames = 256
        val input = java.nio.ByteBuffer.allocateDirect(frames * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val sample = (kotlin.math.sin(2.0 * kotlin.math.PI * 60.0 * i / 44100.0) * 6000.0)
                .toInt()
                .toShort()
            input.putShort(sample)
            input.putShort(sample)
        }
        input.flip()

        processor.queueInput(input)
        val output = processor.output
        assertEquals(frames * 4, output.remaining())
        var peakOut = 0
        while (output.remaining() >= 2) {
            val v = kotlin.math.abs(output.short.toInt())
            if (v > peakOut) peakOut = v
        }
        assertTrue("Expected boosted 60Hz output peak above 6000, got $peakOut", peakOut > 6200)
    }

    @Test
    fun floatingOverlay_offsetsIslandBelowCameraRingLight() {
        val noRingTop = com.example.overlay.FloatingOverlayManager.computeSafeIslandTopDp(
            ringLightEnabled = false,
            ringLightYDp = 12f,
            ringLightSizeDp = 42f
        )
        val withRingTop = com.example.overlay.FloatingOverlayManager.computeSafeIslandTopDp(
            ringLightEnabled = true,
            ringLightYDp = 12f,
            ringLightSizeDp = 42f
        )
        assertEquals(14f, noRingTop, 0.01f)
        assertTrue("Island must sit below Ring Light bottom edge", withRingTop >= 12f + 42f + 8f)
    }

    @Test
    fun subtitleMimeType_detectsSrtVttAssAndTtml() {
        assertEquals(
            androidx.media3.common.MimeTypes.TEXT_VTT,
            com.example.ui.screens.detectSubtitleMimeType("content://docs/movie.vtt")
        )
        assertEquals(
            androidx.media3.common.MimeTypes.TEXT_SSA,
            com.example.ui.screens.detectSubtitleMimeType("content://docs/anime.ass")
        )
        assertEquals(
            androidx.media3.common.MimeTypes.APPLICATION_TTML,
            com.example.ui.screens.detectSubtitleMimeType("content://docs/caption.ttml")
        )
        assertEquals(
            androidx.media3.common.MimeTypes.APPLICATION_SUBRIP,
            com.example.ui.screens.detectSubtitleMimeType("content://docs/hindi.srt")
        )
    }

    @Test
    fun proLicenseManager_generatesAndVerifiesPerDeviceMonthlyAndLifetimeCodes() {
        val secret = "TEST_ADMIN_SECRET_2026"
        val reqA = com.example.pro.ProLicenseManager.computeRequestIdFromSeed("device-a-12345")
        val reqB = com.example.pro.ProLicenseManager.computeRequestIdFromSeed("device-b-99999")
        assertTrue(reqA.startsWith("SHJ-"))
        assertTrue(reqA != reqB)

        val lifetimeCode = com.example.pro.ProLicenseManager.generateUnlockCode(
            secret = secret,
            requestId = reqA,
            plan = com.example.pro.ProPlan.LIFETIME
        )
        assertTrue(lifetimeCode.startsWith("PRO-L-"))
        val lifetimeRes = com.example.pro.ProLicenseManager.verifyUnlockCode(
            code = lifetimeCode,
            requestId = reqA,
            secret = secret
        )
        assertTrue(lifetimeRes is com.example.pro.ProVerificationResult.ValidLifetime)

        // Code from Device A must be rejected on Device B
        val wrongDevice = com.example.pro.ProLicenseManager.verifyUnlockCode(
            code = lifetimeCode,
            requestId = reqB,
            secret = secret
        )
        assertTrue(wrongDevice is com.example.pro.ProVerificationResult.Invalid)

        // Monthly code valid within 30 days and expires after 31 days
        val issueDay = 500L
        val issueMs = (com.example.pro.ProLicenseManager.ORIGIN_EPOCH_DAY + issueDay) * 86_400_000L + 10_000L
        val monthlyCode = com.example.pro.ProLicenseManager.generateUnlockCode(
            secret = secret,
            requestId = reqA,
            plan = com.example.pro.ProPlan.MONTHLY,
            issueDay = issueDay
        )
        assertTrue(monthlyCode.startsWith("PRO-M-"))
        val monthlyActive = com.example.pro.ProLicenseManager.verifyUnlockCode(
            code = monthlyCode,
            requestId = reqA,
            secret = secret,
            nowMs = issueMs + 5 * 86_400_000L
        )
        assertTrue(monthlyActive is com.example.pro.ProVerificationResult.ValidMonthly)

        val monthlyExpired = com.example.pro.ProLicenseManager.verifyUnlockCode(
            code = monthlyCode,
            requestId = reqA,
            secret = secret,
            nowMs = issueMs + 32 * 86_400_000L
        )
        assertTrue(monthlyExpired is com.example.pro.ProVerificationResult.Expired)

        // Clock rollback guard
        val rollback = com.example.pro.ProLicenseManager.verifyUnlockCode(
            code = monthlyCode,
            requestId = reqA,
            secret = secret,
            nowMs = issueMs,
            lastSeenClockMs = issueMs + 10 * 86_400_000L
        )
        assertTrue(rollback is com.example.pro.ProVerificationResult.Invalid)

        // Vault PIN hashing & UPI payment URI
        val pinHash = com.example.pro.ProLicenseManager.hashPin("4321")
        assertTrue(com.example.pro.ProLicenseManager.verifyPin("4321", pinHash))
        assertFalse(com.example.pro.ProLicenseManager.verifyPin("9999", pinHash))

        val upi = com.example.pro.ProLicenseManager.buildUpiPaymentUri(
            upiId = "test@okicici",
            payeeName = "Shubham",
            plan = com.example.pro.ProPlan.MONTHLY,
            requestId = reqA
        )
        assertTrue(upi.startsWith("upi://pay?pa=test%40okicici"))
        assertTrue(upi.contains("am=1.00"))
    }

    @Test
    fun lyricsSourceMode_andFreeThemeCatalog_excludeGeniusAndGateProThemes() {
        val modes = com.example.model.LyricsSourceMode.entries
        assertEquals(1, modes.size)
        assertEquals(com.example.model.LyricsSourceMode.SYNCED_LRC, modes.first())
        assertFalse(modes.any { it.name.contains("GENIUS", ignoreCase = true) })
        assertTrue(ThemeCatalog.isFreeTheme("classic_mist"))
        assertTrue(ThemeCatalog.isFreeTheme("obsidian_glass"))
        assertFalse(ThemeCatalog.isFreeTheme("amoled_black"))
        assertEquals(0xFF000000L, ThemeCatalog.findById("amoled_black").darkBg.value.toLong() ushr 32)
    }

    @Test
    fun appUpdateChecker_parsesManifestReleaseAndComparesVersions() {
        assertEquals(
            "shubham/shujal-music",
            com.example.data.network.AppUpdateChecker.parseGitHubRepoSlug("https://github.com/shubham/shujal-music.git")
        )
        assertEquals(
            "shubham/shujal-music",
            com.example.data.network.AppUpdateChecker.parseGitHubRepoSlug("shubham/shujal-music")
        )

        val updateJson = """
            {
              "versionCode": 5,
              "versionName": "1.0.4",
              "releaseTitle": "Shujal Music v1.0.4",
              "changelog": "New lyrics & equalizer",
              "downloadPageUrl": "https://shubham.github.io/shujal-music/",
              "apkDownloadUrl": "https://github.com/shubham/shujal-music/releases/latest/download/Shujal_Music_Player.apk",
              "apkSizeBytes": 31457280,
              "publishedAt": "2026-12-15T10:00:00Z",
              "forceUpdate": false
            }
        """.trimIndent()
        val parsed = com.example.data.network.AppUpdateChecker.parseUpdateJson(updateJson)
        assertTrue(parsed != null)
        assertEquals(5, parsed!!.versionCode)
        assertEquals("1.0.4", parsed.versionName)
        assertEquals("30.0 MB", parsed.formattedSize)

        val releaseJson = """
            {
              "tag_name": "v1.0.6-b7",
              "name": "Shujal Music v1.0.6",
              "body": "Auto release from GitHub",
              "html_url": "https://github.com/shubham/shujal-music/releases/tag/v1.0.6-b7",
              "published_at": "2026-12-15T12:00:00Z",
              "assets": [
                {
                  "name": "Shujal_Music_Player.apk",
                  "size": 30000000,
                  "browser_download_url": "https://github.com/shubham/shujal-music/releases/download/v1.0.6-b7/Shujal_Music_Player.apk"
                }
              ]
            }
        """.trimIndent()
        val relParsed = com.example.data.network.AppUpdateChecker.parseGitHubReleaseJson(
            releaseJson,
            "shubham/shujal-music",
            "https://shubham.github.io/shujal-music/"
        )
        assertTrue(relParsed != null)
        assertEquals(7, relParsed!!.versionCode)
        assertEquals("1.0.6", relParsed.versionName)
        assertEquals("https://shubham.github.io/shujal-music/", relParsed.downloadPageUrl)

        assertTrue(com.example.data.network.AppUpdateChecker.isNewerVersion(2, "1.0.1", 1, "1.0"))
        assertFalse(com.example.data.network.AppUpdateChecker.isNewerVersion(1, "1.0", 1, "1.0"))
        assertTrue(com.example.data.network.AppUpdateChecker.isNewerVersion(0, "1.2.0", 1, "1.1.9"))
    }

    @Test
    fun proLicenseManager_normalizesLookalikeCharactersInUnlockCode() {
        val secret = "TEST_ADMIN_SECRET_2026"
        val reqId = com.example.pro.ProLicenseManager.computeRequestIdFromSeed("seed-crockford")
        val generated = com.example.pro.ProLicenseManager.generateUnlockCode(
            secret = secret,
            requestId = reqId,
            plan = com.example.pro.ProPlan.LIFETIME
        )
        val withLookalikes = generated.lowercase()
            .replace('0', 'o')
            .replace('1', 'i')
        val res = com.example.pro.ProLicenseManager.verifyUnlockCode(
            code = withLookalikes,
            requestId = reqId,
            secret = secret
        )
        assertTrue(res is com.example.pro.ProVerificationResult.ValidLifetime)
    }

    @Test
    fun videoDownloadOption_reportsSizeAndHdGateCorrectly() {
        val hd = com.example.data.network.VideoDownloadOption(
            id = "hd1",
            label = "1080p MP4",
            qualityLabel = "1080p Full HD",
            formatLabel = "MP4",
            isAudioOnly = false,
            url = "https://example.com/1080.mp4",
            mimeType = "video/mp4",
            fileExt = "mp4",
            sizeBytes = 25L * 1_048_576L,
            heightPx = 1080
        )
        assertTrue(hd.isHd720Plus)
        assertEquals("25.0 MB", hd.formattedSize)

        val sd = hd.copy(id = "sd1", qualityLabel = "360p", heightPx = 360, sizeBytes = 8L * 1_048_576L)
        assertFalse(sd.isHd720Plus)
        assertEquals("8.0 MB", sd.formattedSize)

        val audio = hd.copy(
            id = "m4a1",
            qualityLabel = "128 kbps",
            formatLabel = "M4A Audio",
            isAudioOnly = true,
            heightPx = 0,
            sizeBytes = 0L
        )
        assertFalse(audio.isHd720Plus)
        assertEquals("Size auto", audio.formattedSize)
    }
}



