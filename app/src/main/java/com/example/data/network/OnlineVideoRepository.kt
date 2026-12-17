package com.example.data.network

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class VideoDownloadOption(
    val id: String,
    val label: String,
    val qualityLabel: String,
    val formatLabel: String,
    val isAudioOnly: Boolean,
    val url: String,
    val mimeType: String,
    val fileExt: String,
    val sizeBytes: Long = 0L,
    val heightPx: Int = 0
) {
    val isHd720Plus: Boolean get() = !isAudioOnly && heightPx >= 720
    val formattedSize: String
        get() = if (sizeBytes > 0L) OnlineVideoRepository.formatBytes(sizeBytes) else "Size auto"
}

class OnlineVideoRepository {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .addInterceptor { chain ->
            val req = chain.request().newBuilder()
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                )
                .header("Accept-Language", "en-IN,en;q=0.9,hi;q=0.8")
                .build()
            chain.proceed(req)
        }
        .build()

    private val pipedMirrors = listOf(
        "https://pipedapi.kavin.rocks",
        "https://pipedapi.adminforge.de",
        "https://api.piped.private.coffee"
    )

    private val invidiousMirrors = listOf(
        "https://inv.nadeko.net",
        "https://yewtu.be",
        "https://invidious.nerdvpn.de"
    )

    private fun parseDurationTextToMs(text: String): Long {
        val parts = text.trim().split(":").mapNotNull { it.toLongOrNull() }
        val seconds = when (parts.size) {
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            2 -> parts[0] * 60 + parts[1]
            1 -> parts[0]
            else -> 0L
        }
        return (seconds * 1000L).coerceAtLeast(0L)
    }

    private fun JSONObject.extractRunsText(key: String): String {
        val obj = optJSONObject(key) ?: return ""
        obj.optString("simpleText").takeIf { it.isNotBlank() }?.let { return it }
        val runs = obj.optJSONArray("runs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            sb.append(runs.optJSONObject(i)?.optString("text").orEmpty())
        }
        return sb.toString().trim()
    }

    private fun collectVideoRenderers(node: Any?, out: MutableList<VideoItem>) {
        if (out.size >= 35 || node == null) return
        when (node) {
            is JSONObject -> {
                val vr = node.optJSONObject("videoRenderer")
                    ?: node.optJSONObject("videoWithContextRenderer")
                if (vr != null) {
                    val vid = vr.optString("videoId").trim()
                    if (vid.length == 11) {
                        val title = vr.extractRunsText("title")
                            .ifBlank { vr.extractRunsText("headline") }
                        val channel = vr.extractRunsText("ownerText")
                            .ifBlank { vr.extractRunsText("shortBylineText") }
                            .ifBlank { vr.extractRunsText("longBylineText") }
                            .ifBlank { "YouTube India" }
                        val durationStr = vr.extractRunsText("lengthText")
                        val viewsStr = vr.extractRunsText("shortViewCountText")
                            .ifBlank { vr.extractRunsText("viewCountText") }

                        if (title.isNotBlank()) {
                            val sub = buildString {
                                append(channel)
                                if (viewsStr.isNotBlank()) {
                                    append(" • ")
                                    append(viewsStr)
                                }
                            }
                            out += VideoItem(
                                id = "yt_$vid",
                                title = title,
                                subtitle = sub,
                                uri = "https://www.youtube.com/watch?v=$vid",
                                thumbnailUri = "https://i.ytimg.com/vi/$vid/hqdefault.jpg",
                                durationMs = parseDurationTextToMs(durationStr),
                                width = 1280,
                                height = 720,
                                mimeType = "video/mp4",
                                folderPath = "YouTube India",
                                isOnline = true,
                                description = "YouTube India Video",
                                youtubeId = vid
                            )
                        }
                    }
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k != "videoRenderer" && k != "videoWithContextRenderer") {
                        collectVideoRenderers(node.opt(k), out)
                    }
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    collectVideoRenderers(node.opt(i), out)
                }
            }
        }
    }

    private fun searchYouTubeInnertube(query: String): List<VideoItem> {
        return runCatching {
            val payload = JSONObject().apply {
                put("query", query)
                put(
                    "context",
                    JSONObject().put(
                        "client",
                        JSONObject()
                            .put("clientName", "WEB")
                            .put("clientVersion", "2.20241126.01.00")
                            .put("hl", "en")
                            .put("gl", "IN")
                    )
                )
            }
            val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
                .post(body)
                .header("Origin", "https://www.youtube.com")
                .header("Referer", "https://www.youtube.com/")
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val raw = resp.body?.string().orEmpty()
                if (raw.isBlank()) return emptyList()
                val list = mutableListOf<VideoItem>()
                collectVideoRenderers(JSONObject(raw), list)
                list.distinctBy { it.youtubeId }
            }
        }.getOrElse { emptyList() }
    }

    private fun searchYouTubeHtmlFallback(query: String): List<VideoItem> {
        return runCatching {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val req = Request.Builder()
                .url("https://www.youtube.com/results?search_query=$encoded&gl=IN&hl=en")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val html = resp.body?.string().orEmpty()
                val marker = "var ytInitialData = "
                val startIdx = html.indexOf(marker)
                if (startIdx < 0) return emptyList()
                val jsonStart = startIdx + marker.length
                val endIdx = html.indexOf(";</script>", jsonStart).takeIf { it > jsonStart }
                    ?: return emptyList()
                val jsonStr = html.substring(jsonStart, endIdx)
                val list = mutableListOf<VideoItem>()
                collectVideoRenderers(JSONObject(jsonStr), list)
                list.distinctBy { it.youtubeId }
            }
        }.getOrElse { emptyList() }
    }

    private fun searchPipedFallback(query: String): List<VideoItem> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        for (mirror in pipedMirrors) {
            val res = runCatching {
                val req = Request.Builder()
                    .url("$mirror/search?q=$encoded&filter=videos")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList<VideoItem>()
                    val raw = resp.body?.string().orEmpty()
                    val arr = JSONObject(raw).optJSONArray("items") ?: return@use emptyList()
                    buildList {
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val urlPath = obj.optString("url")
                            val vid = urlPath.substringAfter("v=", "").take(11)
                            if (vid.length != 11) continue
                            val title = obj.optString("title").trim()
                            if (title.isBlank()) continue
                            val uploader = obj.optString("uploaderName").ifBlank { "YouTube India" }
                            val durSec = obj.optLong("duration", 0L).coerceAtLeast(0L)
                            add(
                                VideoItem(
                                    id = "yt_$vid",
                                    title = title,
                                    subtitle = uploader,
                                    uri = "https://www.youtube.com/watch?v=$vid",
                                    thumbnailUri = "https://i.ytimg.com/vi/$vid/hqdefault.jpg",
                                    durationMs = durSec * 1000L,
                                    width = 1280,
                                    height = 720,
                                    mimeType = "video/mp4",
                                    folderPath = "YouTube India",
                                    isOnline = true,
                                    youtubeId = vid
                                )
                            )
                        }
                    }
                }
            }.getOrNull().orEmpty()
            if (res.isNotEmpty()) return res
        }
        return emptyList()
    }

    suspend fun searchOnlineVideos(query: String): Result<List<VideoItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = query.trim()
            val effectiveQuery = if (trimmed.isBlank()) {
                "trending hindi song video india"
            } else {
                trimmed
            }

            var results = searchYouTubeInnertube(effectiveQuery)
            if (results.isEmpty()) {
                results = searchYouTubeHtmlFallback(effectiveQuery)
            }
            if (results.isEmpty()) {
                results = searchPipedFallback(effectiveQuery)
            }

            if (results.isEmpty()) {
                error("Could not load YouTube India videos for \"$effectiveQuery\". Check internet connection and retry.")
            }
            results.take(30)
        }
    }

    suspend fun fetchTrendingVideos(): Result<List<VideoItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val queries = listOf(
                "trending hindi video songs india 2025",
                "new bollywood video song india"
            )
            val merged = mutableListOf<VideoItem>()
            for (q in queries) {
                val res = searchYouTubeInnertube(q).ifEmpty { searchYouTubeHtmlFallback(q) }
                merged += res
                if (merged.size >= 24) break
            }
            if (merged.isEmpty()) {
                merged += searchPipedFallback("hindi song video")
            }
            val unique = merged.distinctBy { it.youtubeId ?: it.id }.take(30)
            if (unique.isEmpty()) {
                error("Unable to load trending Indian YouTube videos. Check internet connection.")
            }
            unique
        }
    }

    suspend fun resolveDirectPlayableUrl(youtubeId: String): String? = withContext(Dispatchers.IO) {
        if (youtubeId.isBlank()) return@withContext null
        // 1. Try Piped HLS / muxed MP4 stream
        for (mirror in pipedMirrors) {
            val url = runCatching {
                val req = Request.Builder().url("$mirror/streams/$youtubeId").build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val json = JSONObject(resp.body?.string().orEmpty())
                    val hls = json.optString("hls").takeIf { it.startsWith("http") }
                    if (hls != null) return@use hls
                    val streams = json.optJSONArray("videoStreams") ?: return@use null
                    for (i in 0 until streams.length()) {
                        val s = streams.optJSONObject(i) ?: continue
                        val videoOnly = s.optBoolean("videoOnly", true)
                        val streamUrl = s.optString("url")
                        if (!videoOnly && streamUrl.startsWith("http")) {
                            return@use streamUrl
                        }
                    }
                    null
                }
            }.getOrNull()
            if (!url.isNullOrBlank()) return@withContext url
        }

        // 2. Try Invidious formatStreams (muxed MP4)
        for (mirror in invidiousMirrors) {
            val url = runCatching {
                val req = Request.Builder().url("$mirror/api/v1/videos/$youtubeId").build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val json = JSONObject(resp.body?.string().orEmpty())
                    val hls = json.optString("hlsUrl").takeIf { it.startsWith("http") }
                    if (hls != null) return@use hls
                    val formats = json.optJSONArray("formatStreams") ?: return@use null
                    for (i in 0 until formats.length()) {
                        val f = formats.optJSONObject(i) ?: continue
                        val streamUrl = f.optString("url")
                        if (streamUrl.startsWith("http")) return@use streamUrl
                    }
                    null
                }
            }.getOrNull()
            if (!url.isNullOrBlank()) return@withContext url
        }
        null
    }

    fun buildDirectUrlVideo(rawUrl: String, customTitle: String = ""): VideoItem {
        val cleanUrl = rawUrl.trim()
        val ytMatch = Regex("(?:youtube\\.com/watch\\?v=|youtu\\.be/|youtube\\.com/shorts/)([A-Za-z0-9_-]{11})")
            .find(cleanUrl)
        val ytId = ytMatch?.groupValues?.getOrNull(1)
        if (ytId != null) {
            val title = customTitle.trim().ifBlank { "YouTube Video ($ytId)" }
            return VideoItem(
                id = "yt_$ytId",
                title = title,
                subtitle = "YouTube Link",
                uri = "https://www.youtube.com/watch?v=$ytId",
                thumbnailUri = "https://i.ytimg.com/vi/$ytId/hqdefault.jpg",
                mimeType = "video/mp4",
                folderPath = "YouTube India",
                isOnline = true,
                youtubeId = ytId
            )
        }

        val inferredTitle = customTitle.trim().ifBlank {
            cleanUrl.substringAfterLast('/').substringBefore('?').substringBeforeLast('.')
                .replace("%20", " ").replace("_", " ").ifBlank { "Online Stream Video" }
        }
        val mime = when {
            cleanUrl.contains(".m3u8", ignoreCase = true) -> "application/x-mpegURL"
            cleanUrl.contains(".webm", ignoreCase = true) -> "video/webm"
            cleanUrl.contains(".mkv", ignoreCase = true) -> "video/x-matroska"
            else -> "video/mp4"
        }
        return VideoItem(
            id = "url_vid_${cleanUrl.hashCode()}",
            title = inferredTitle,
            subtitle = "Direct Stream URL",
            uri = cleanUrl,
            mimeType = mime,
            folderPath = "Direct URL",
            isOnline = true
        )
    }

    private fun probeContentLength(url: String): Long {
        if (!url.startsWith("http")) return 0L
        runCatching {
            val headReq = Request.Builder().url(url).head().build()
            client.newCall(headReq).execute().use { resp ->
                val len = resp.header("Content-Length")?.toLongOrNull() ?: 0L
                if (len > 0L) return len
            }
        }
        return runCatching {
            val rangeReq = Request.Builder().url(url).header("Range", "bytes=0-0").build()
            client.newCall(rangeReq).execute().use { resp ->
                val cr = resp.header("Content-Range").orEmpty() // e.g. bytes 0-0/1234567
                cr.substringAfterLast('/', "").trim().toLongOrNull()
                    ?: (resp.header("Content-Length")?.toLongOrNull() ?: 0L)
            }
        }.getOrDefault(0L)
    }

    suspend fun fetchDownloadOptions(video: VideoItem): Result<List<VideoDownloadOption>> = withContext(Dispatchers.IO) {
        runCatching {
            val candidates = mutableListOf<VideoDownloadOption>()
            val ytId = video.youtubeId
            if (!ytId.isNullOrBlank()) {
                for (mirror in pipedMirrors) {
                    val fetched = runCatching {
                        val req = Request.Builder().url("$mirror/streams/$ytId").build()
                        client.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) return@use emptyList<VideoDownloadOption>()
                            val json = JSONObject(resp.body?.string().orEmpty())
                            val durationSec = json.optLong("duration", video.durationMs / 1000L).coerceAtLeast(1L)
                            val list = mutableListOf<VideoDownloadOption>()

                            val vStreams = json.optJSONArray("videoStreams")
                            if (vStreams != null) {
                                for (i in 0 until vStreams.length()) {
                                    val s = vStreams.optJSONObject(i) ?: continue
                                    val videoOnly = s.optBoolean("videoOnly", true)
                                    val url = s.optString("url")
                                    if (videoOnly || !url.startsWith("http")) continue
                                    val quality = s.optString("quality").ifBlank { "360p" }
                                    val height = quality.filter { it.isDigit() }.toIntOrNull() ?: 360
                                    val mime = s.optString("mimeType").substringBefore(";").ifBlank { "video/mp4" }
                                    val ext = if (mime.contains("webm")) "webm" else "mp4"
                                    val bitrate = s.optLong("bitrate", 0L)
                                    var size = s.optLong("contentLength", 0L)
                                    if (size <= 0L && bitrate > 0L) {
                                        size = (bitrate * durationSec) / 8L
                                    }
                                    list += VideoDownloadOption(
                                        id = "v_${height}_$i",
                                        label = "$quality ${ext.uppercase()} Video",
                                        qualityLabel = quality,
                                        formatLabel = ext.uppercase(),
                                        isAudioOnly = false,
                                        url = url,
                                        mimeType = mime,
                                        fileExt = ext,
                                        sizeBytes = size,
                                        heightPx = height
                                    )
                                }
                            }

                            val aStreams = json.optJSONArray("audioStreams")
                            if (aStreams != null) {
                                for (i in 0 until aStreams.length()) {
                                    val s = aStreams.optJSONObject(i) ?: continue
                                    val url = s.optString("url")
                                    if (!url.startsWith("http")) continue
                                    val bitrate = s.optLong("bitrate", 0L)
                                    val kbps = (bitrate / 1000L).toInt().coerceAtLeast(64)
                                    val mime = s.optString("mimeType").substringBefore(";").ifBlank { "audio/mp4" }
                                    val ext = if (mime.contains("webm")) "webm" else "m4a"
                                    var size = s.optLong("contentLength", 0L)
                                    if (size <= 0L && bitrate > 0L) {
                                        size = (bitrate * durationSec) / 8L
                                    }
                                    list += VideoDownloadOption(
                                        id = "a_${kbps}_$i",
                                        label = "Audio ${kbps}kbps (${ext.uppercase()})",
                                        qualityLabel = "${kbps} kbps",
                                        formatLabel = ext.uppercase(),
                                        isAudioOnly = true,
                                        url = url,
                                        mimeType = mime,
                                        fileExt = ext,
                                        sizeBytes = size,
                                        heightPx = kbps
                                    )
                                }
                            }
                            list
                        }
                    }.getOrNull().orEmpty()
                    if (fetched.isNotEmpty()) {
                        candidates += fetched
                        break
                    }
                }

                if (candidates.isEmpty()) {
                    for (mirror in invidiousMirrors) {
                        val fetched = runCatching {
                            val req = Request.Builder().url("$mirror/api/v1/videos/$ytId").build()
                            client.newCall(req).execute().use { resp ->
                                if (!resp.isSuccessful) return@use emptyList<VideoDownloadOption>()
                                val json = JSONObject(resp.body?.string().orEmpty())
                                val durationSec = json.optLong("lengthSeconds", video.durationMs / 1000L).coerceAtLeast(1L)
                                val list = mutableListOf<VideoDownloadOption>()
                                val formats = json.optJSONArray("formatStreams")
                                if (formats != null) {
                                    for (i in 0 until formats.length()) {
                                        val f = formats.optJSONObject(i) ?: continue
                                        val url = f.optString("url")
                                        if (!url.startsWith("http")) continue
                                        val quality = f.optString("qualityLabel").ifBlank { "360p" }
                                        val height = quality.filter { it.isDigit() }.toIntOrNull() ?: 360
                                        val ext = f.optString("container").ifBlank { "mp4" }.lowercase()
                                        val mime = if (ext == "webm") "video/webm" else "video/mp4"
                                        val clen = f.optString("clen").toLongOrNull() ?: 0L
                                        val bitrate = f.optString("bitrate").toLongOrNull() ?: 0L
                                        val size = if (clen > 0L) clen else if (bitrate > 0L) (bitrate * durationSec) / 8L else 0L
                                        list += VideoDownloadOption(
                                            id = "iv_${height}_$i",
                                            label = "$quality ${ext.uppercase()} Video",
                                            qualityLabel = quality,
                                            formatLabel = ext.uppercase(),
                                            isAudioOnly = false,
                                            url = url,
                                            mimeType = mime,
                                            fileExt = ext,
                                            sizeBytes = size,
                                            heightPx = height
                                        )
                                    }
                                }
                                val adaptive = json.optJSONArray("adaptiveFormats")
                                if (adaptive != null) {
                                    for (i in 0 until adaptive.length()) {
                                        val f = adaptive.optJSONObject(i) ?: continue
                                        val type = f.optString("type")
                                        val url = f.optString("url")
                                        if (!type.startsWith("audio/") || !url.startsWith("http")) continue
                                        val bitrate = f.optString("bitrate").toLongOrNull() ?: 0L
                                        val kbps = (bitrate / 1000L).toInt().coerceAtLeast(64)
                                        val ext = if (type.contains("webm")) "webm" else "m4a"
                                        val mime = type.substringBefore(";").ifBlank { "audio/mp4" }
                                        val clen = f.optString("clen").toLongOrNull() ?: 0L
                                        val size = if (clen > 0L) clen else if (bitrate > 0L) (bitrate * durationSec) / 8L else 0L
                                        list += VideoDownloadOption(
                                            id = "ia_${kbps}_$i",
                                            label = "Audio ${kbps}kbps (${ext.uppercase()})",
                                            qualityLabel = "${kbps} kbps",
                                            formatLabel = ext.uppercase(),
                                            isAudioOnly = true,
                                            url = url,
                                            mimeType = mime,
                                            fileExt = ext,
                                            sizeBytes = size,
                                            heightPx = kbps
                                        )
                                    }
                                }
                                list
                            }
                        }.getOrNull().orEmpty()
                        if (fetched.isNotEmpty()) {
                            candidates += fetched
                            break
                        }
                    }
                }
            } else if (video.uri.startsWith("http://") || video.uri.startsWith("https://")) {
                if (!video.uri.contains(".m3u8", ignoreCase = true)) {
                    val size = probeContentLength(video.uri)
                    val ext = when {
                        video.mimeType.contains("webm") -> "webm"
                        video.mimeType.contains("matroska") -> "mkv"
                        else -> "mp4"
                    }
                    candidates += VideoDownloadOption(
                        id = "direct_video",
                        label = "${video.resolutionLabel} ${ext.uppercase()} Video",
                        qualityLabel = video.resolutionLabel,
                        formatLabel = ext.uppercase(),
                        isAudioOnly = false,
                        url = video.uri,
                        mimeType = video.mimeType,
                        fileExt = ext,
                        sizeBytes = size,
                        heightPx = video.height.coerceAtLeast(480)
                    )
                }
            }

            require(candidates.isNotEmpty()) {
                "No downloadable MP4/Audio streams available for this video right now."
            }

            val dedupedVideos = candidates.filter { !it.isAudioOnly }
                .distinctBy { "${it.qualityLabel}_${it.formatLabel}" }
                .sortedByDescending { it.heightPx }
            val dedupedAudios = candidates.filter { it.isAudioOnly }
                .distinctBy { "${it.heightPx}_${it.formatLabel}" }
                .sortedByDescending { it.heightPx }
                .take(4)

            val combined = dedupedVideos + dedupedAudios
            coroutineScope {
                combined.map { opt ->
                    async {
                        if (opt.sizeBytes > 0L) opt
                        else opt.copy(sizeBytes = probeContentLength(opt.url))
                    }
                }.awaitAll()
            }
        }
    }

    suspend fun downloadMediaWithProgress(
        context: Context,
        video: VideoItem,
        option: VideoDownloadOption,
        onProgress: (Float) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val safeTitle = video.title.replace(Regex("[^a-zA-Z0-9._ -]"), "_").trim().take(48).ifBlank { "Shujal_Media" }
            val suffix = if (option.isAudioOnly) "Audio_${option.qualityLabel.replace(" ", "")}" else option.qualityLabel
            val fileName = "${safeTitle}_$suffix.${option.fileExt}"
            val tempFile = File(context.cacheDir, "dl_${System.currentTimeMillis()}.${option.fileExt}")

            try {
                val req = Request.Builder().url(option.url).build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("Download server returned HTTP ${resp.code}")
                    val body = resp.body ?: error("Empty download response")
                    val total = body.contentLength().takeIf { it > 0L } ?: option.sizeBytes
                    var downloaded = 0L
                    body.byteStream().use { input ->
                        tempFile.outputStream().use { out ->
                            val buf = ByteArray(16 * 1024)
                            var lastEmit = 0L
                            while (true) {
                                val read = input.read(buf)
                                if (read == -1) break
                                out.write(buf, 0, read)
                                downloaded += read
                                if (total > 0L) {
                                    val now = System.currentTimeMillis()
                                    if (now - lastEmit >= 120L) {
                                        lastEmit = now
                                        onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                                    }
                                }
                            }
                        }
                    }
                }
                onProgress(1f)
                require(tempFile.length() > 0L) { "Downloaded file was empty" }

                val resolver = context.contentResolver
                if (option.isAudioOnly) {
                    val values = ContentValues().apply {
                        put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                        put(MediaStore.Audio.Media.TITLE, "${video.title} (${option.qualityLabel})")
                        put(MediaStore.Audio.Media.MIME_TYPE, option.mimeType)
                        put(MediaStore.Audio.Media.IS_MUSIC, 1)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/ShujalPro")
                            put(MediaStore.Audio.Media.IS_PENDING, 1)
                        }
                    }
                    val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                        ?: error("Could not save audio to Music/ShujalPro")
                    resolver.openOutputStream(uri)?.use { out -> tempFile.inputStream().use { it.copyTo(out) } }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
                    }
                    "Saved audio \"$fileName\" to Music/ShujalPro"
                } else {
                    val values = ContentValues().apply {
                        put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                        put(MediaStore.Video.Media.TITLE, "${video.title} (${option.qualityLabel})")
                        put(MediaStore.Video.Media.MIME_TYPE, option.mimeType)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/ShujalVideos")
                            put(MediaStore.Video.Media.IS_PENDING, 1)
                        }
                    }
                    val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                        ?: error("Could not save video to Movies/ShujalVideos")
                    resolver.openOutputStream(uri)?.use { out -> tempFile.inputStream().use { it.copyTo(out) } }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                    }
                    "Saved video \"$fileName\" to Movies/ShujalVideos"
                }
            } finally {
                tempFile.delete()
            }
        }
    }

    companion object {
        fun formatBytes(bytes: Long): String {
            if (bytes <= 0L) return "0 B"
            val kb = bytes / 1024.0
            val mb = kb / 1024.0
            val gb = mb / 1024.0
            return when {
                gb >= 1.0 -> "%.2f GB".format(gb)
                mb >= 1.0 -> "%.1f MB".format(mb)
                kb >= 1.0 -> "%.0f KB".format(kb)
                else -> "$bytes B"
            }
        }
    }
}
