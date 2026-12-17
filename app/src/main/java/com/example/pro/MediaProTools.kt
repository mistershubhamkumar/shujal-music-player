package com.example.pro

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID

data class DetailedAudioInfo(
    val title: String,
    val bitrateKbps: Int,
    val sampleRateHz: Int,
    val channels: Int,
    val mimeType: String,
    val durationMs: Long,
    val fileSizeBytes: Long
)

data class VaultMediaItem(
    val id: String,
    val title: String,
    val isVideo: Boolean,
    val filePath: String,
    val addedAtMs: Long
)

object MediaProTools {

    suspend fun inspectAudioMetadata(context: Context, uriString: String, fallbackTitle: String, fallbackSize: Long): DetailedAudioInfo =
        withContext(Dispatchers.IO) {
            val uri = Uri.parse(uriString)
            var bitrateKbps = 0
            var sampleRate = 0
            var channels = 0
            var mime = "audio/mpeg"
            var durationMs = 0L

            val retriever = MediaMetadataRetriever()
            runCatching {
                retriever.setDataSource(context, uri)
                bitrateKbps = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0) / 1000
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    sampleRate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull() ?: 0
                }
                mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE) ?: mime
            }
            runCatching { retriever.release() }

            val extractor = MediaExtractor()
            runCatching {
                extractor.setDataSource(context, uri, null)
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val trackMime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (trackMime.startsWith("audio/")) {
                        mime = trackMime
                        if (sampleRate == 0 && fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        if (bitrateKbps == 0 && fmt.containsKey(MediaFormat.KEY_BIT_RATE)) {
                            bitrateKbps = fmt.getInteger(MediaFormat.KEY_BIT_RATE) / 1000
                        }
                        break
                    }
                }
            }
            runCatching { extractor.release() }

            DetailedAudioInfo(
                title = fallbackTitle,
                bitrateKbps = bitrateKbps,
                sampleRateHz = sampleRate,
                channels = channels,
                mimeType = mime,
                durationMs = durationMs,
                fileSizeBytes = fallbackSize
            )
        }

    suspend fun trimAudioToMediaStore(
        context: Context,
        sourceUri: String,
        outputTitle: String,
        startMs: Long,
        endMs: Long
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(endMs > startMs + 500L) { "Select at least 1 second range to trim." }
            val safeName = outputTitle.replace(Regex("[^a-zA-Z0-9._ -]"), "_").take(40).ifBlank { "Trimmed_Clip" }
            val tempOut = File(context.cacheDir, "${safeName}_${System.currentTimeMillis()}.m4a")
            var muxed = false

            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, Uri.parse(sourceUri), null)
                var audioTrackIdx = -1
                var audioFormat: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/mp4a") || mime.startsWith("audio/aac")) {
                        audioTrackIdx = i
                        audioFormat = fmt
                        break
                    }
                }
                if (audioTrackIdx >= 0 && audioFormat != null) {
                    extractor.selectTrack(audioTrackIdx)
                    val muxer = MediaMuxer(tempOut.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                    val outTrack = muxer.addTrack(audioFormat)
                    muxer.start()
                    extractor.seekTo(startMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    val buf = ByteBuffer.allocate(512 * 1024)
                    val info = MediaCodec.BufferInfo()
                    val startUs = startMs * 1000L
                    val endUs = endMs * 1000L
                    while (true) {
                        info.offset = 0
                        info.size = extractor.readSampleData(buf, 0)
                        if (info.size < 0) break
                        val pts = extractor.sampleTime
                        if (pts > endUs) break
                        if (pts >= startUs) {
                            info.presentationTimeUs = (pts - startUs).coerceAtLeast(0L)
                            info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                                MediaCodec.BUFFER_FLAG_KEY_FRAME
                            } else 0
                            muxer.writeSampleData(outTrack, buf, info)
                        }
                        extractor.advance()
                    }
                    muxer.stop()
                    muxer.release()
                    muxed = tempOut.length() > 0L
                }
            } finally {
                runCatching { extractor.release() }
            }

            if (!muxed) {
                // Byte-range copy fallback for raw MP3 / non-AAC containers
                val outMp3 = File(context.cacheDir, "${safeName}_${System.currentTimeMillis()}.mp3")
                val rawBytes = context.contentResolver.openInputStream(Uri.parse(sourceUri))?.use { it.readBytes() }
                    ?: error("Unable to read audio file for trimming")
                val retriever = MediaMetadataRetriever()
                val totalMs = runCatching {
                    retriever.setDataSource(context, Uri.parse(sourceUri))
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                }.getOrDefault(0L)
                runCatching { retriever.release() }
                val dur = totalMs.coerceAtLeast(endMs)
                val startByte = ((startMs.toDouble() / dur.toDouble()) * rawBytes.size).toInt().coerceIn(0, rawBytes.size)
                val endByte = ((endMs.toDouble() / dur.toDouble()) * rawBytes.size).toInt().coerceIn(startByte, rawBytes.size)
                outMp3.writeBytes(rawBytes.copyOfRange(startByte, endByte))
                val saved = insertAudioToMediaStore(context, outMp3, "$safeName (Trimmed)", "audio/mpeg", "mp3")
                outMp3.delete()
                return@runCatching saved
            }

            val saved = insertAudioToMediaStore(context, tempOut, "$safeName (Trimmed)", "audio/mp4", "m4a")
            tempOut.delete()
            saved
        }
    }

    suspend fun extractAudioFromVideo(
        context: Context,
        videoUri: String,
        title: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = title.replace(Regex("[^a-zA-Z0-9._ -]"), "_").take(40).ifBlank { "Extracted_Audio" }
            val tempOut = File(context.cacheDir, "${safeName}_${System.currentTimeMillis()}.m4a")
            val extractor = MediaExtractor()
            var muxed = false
            try {
                extractor.setDataSource(context, Uri.parse(videoUri), null)
                var audioIdx = -1
                var audioFmt: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/")) {
                        audioIdx = i
                        audioFmt = fmt
                        break
                    }
                }
                require(audioIdx >= 0 && audioFmt != null) { "No extractable audio track found in this video." }
                extractor.selectTrack(audioIdx)
                val mime = audioFmt.getString(MediaFormat.KEY_MIME).orEmpty()
                val outFormat = if (mime.contains("opus") || mime.contains("vorbis")) {
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
                } else {
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
                }
                val muxer = MediaMuxer(tempOut.absolutePath, outFormat)
                val outTrack = muxer.addTrack(audioFmt)
                muxer.start()
                val buf = ByteBuffer.allocate(512 * 1024)
                val info = MediaCodec.BufferInfo()
                while (true) {
                    info.offset = 0
                    info.size = extractor.readSampleData(buf, 0)
                    if (info.size < 0) break
                    info.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                    info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                        MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else 0
                    muxer.writeSampleData(outTrack, buf, info)
                    extractor.advance()
                }
                muxer.stop()
                muxer.release()
                muxed = tempOut.length() > 0L
            } finally {
                runCatching { extractor.release() }
            }
            require(muxed) { "Audio extraction produced an empty file." }
            val saved = insertAudioToMediaStore(context, tempOut, "$safeName (Audio)", "audio/mp4", "m4a")
            tempOut.delete()
            saved
        }
    }

    private fun insertAudioToMediaStore(
        context: Context,
        sourceFile: File,
        displayTitle: String,
        mimeType: String,
        ext: String
    ): String {
        val fileName = "${displayTitle.replace(Regex("[^a-zA-Z0-9._ -]"), "_")}.$ext"
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Audio.Media.TITLE, displayTitle)
            put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
            put(MediaStore.Audio.Media.IS_MUSIC, 1)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/ShujalPro")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not save audio to Music/ShujalPro")
        resolver.openOutputStream(uri)?.use { out ->
            sourceFile.inputStream().use { inp -> inp.copyTo(out) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        }
        return "Saved \"$fileName\" to Music/ShujalPro"
    }

    // --- Private PIN-Protected Vault Storage ---
    private fun vaultDir(context: Context): File = File(context.filesDir, "private_vault").apply { mkdirs() }
    private fun vaultIndexFile(context: Context): File = File(vaultDir(context), "vault_index.json")

    fun loadVaultItems(context: Context): List<VaultMediaItem> {
        val idxFile = vaultIndexFile(context)
        if (!idxFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(idxFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val path = obj.optString("filePath")
                    if (path.isNotBlank() && File(path).exists()) {
                        add(
                            VaultMediaItem(
                                id = obj.optString("id"),
                                title = obj.optString("title", "Private Media"),
                                isVideo = obj.optBoolean("isVideo", false),
                                filePath = path,
                                addedAtMs = obj.optLong("addedAtMs", 0L)
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveVaultItems(context: Context, items: List<VaultMediaItem>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("isVideo", item.isVideo)
                    put("filePath", item.filePath)
                    put("addedAtMs", item.addedAtMs)
                }
            )
        }
        vaultIndexFile(context).writeText(arr.toString())
    }

    suspend fun importIntoVault(context: Context, sourceUri: Uri, isVideo: Boolean): Result<VaultMediaItem> =
        withContext(Dispatchers.IO) {
            runCatching {
                val id = UUID.randomUUID().toString()
                val ext = if (isVideo) "mp4" else "m4a"
                val dest = File(vaultDir(context), "$id.$ext")
                context.contentResolver.openInputStream(sourceUri)?.use { inp ->
                    dest.outputStream().use { out -> inp.copyTo(out) }
                } ?: error("Could not read selected file")
                val name = sourceUri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')
                    ?.takeIf { it.isNotBlank() } ?: if (isVideo) "Private Video" else "Private Song"
                val item = VaultMediaItem(
                    id = id,
                    title = name,
                    isVideo = isVideo,
                    filePath = dest.absolutePath,
                    addedAtMs = System.currentTimeMillis()
                )
                val updated = loadVaultItems(context) + item
                saveVaultItems(context, updated)
                item
            }
        }

    fun removeFromVault(context: Context, itemId: String) {
        val items = loadVaultItems(context)
        items.firstOrNull { it.id == itemId }?.let { runCatching { File(it.filePath).delete() } }
        saveVaultItems(context, items.filterNot { it.id == itemId })
    }
}
