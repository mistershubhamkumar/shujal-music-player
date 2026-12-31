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
import java.security.MessageDigest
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
                val transcoded = transcodeAndTrimAudioToAac(context, sourceUri, tempOut, startMs, endMs)
                if (transcoded && tempOut.length() > 0L) {
                    val saved = insertAudioToMediaStore(context, tempOut, "$safeName (Trimmed)", "audio/mp4", "m4a")
                    tempOut.delete()
                    return@runCatching saved
                }
                tempOut.delete()
                error("Could not decode and trim this audio format cleanly.")
            }

            val saved = insertAudioToMediaStore(context, tempOut, "$safeName (Trimmed)", "audio/mp4", "m4a")
            tempOut.delete()
            saved
        }
    }

    private fun transcodeAndTrimAudioToAac(
        context: Context,
        sourceUri: String,
        outputFile: File,
        startMs: Long,
        endMs: Long
    ): Boolean {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        return runCatching {
            extractor.setDataSource(context, Uri.parse(sourceUri), null)
            var audioTrackIdx = -1
            var inputFmt: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIdx = i
                    inputFmt = fmt
                    break
                }
            }
            if (audioTrackIdx < 0 || inputFmt == null) return@runCatching false

            val inputMime = inputFmt.getString(MediaFormat.KEY_MIME) ?: return@runCatching false
            var sampleRate = if (inputFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44100
            var channelCount = if (inputFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
            } else 2

            extractor.selectTrack(audioTrackIdx)
            val startUs = startMs * 1000L
            val endUs = endMs * 1000L
            extractor.seekTo((startUs - 500_000L).coerceAtLeast(0L), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            decoder = MediaCodec.createDecoderByType(inputMime).apply {
                configure(inputFmt, null, null, 0)
                start()
            }

            fun createEncoder(sr: Int, ch: Int): MediaCodec {
                val outFmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sr, ch).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, android.media.MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
                }
                return MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                    configure(outFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    start()
                }
            }

            encoder = createEncoder(sampleRate, channelCount)
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxerTrackIdx = -1
            var muxerStarted = false

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var extractorDone = false
            var decoderDone = false
            var encoderDone = false
            var pendingPcm: ByteArray? = null
            var pendingPcmOffset = 0
            var nextOutPtsUs = 0L

            while (!encoderDone) {
                if (!extractorDone) {
                    val inIdx = decoder!!.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val inBuf = decoder!!.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        val ptsUs = extractor.sampleTime
                        if (sampleSize < 0 || ptsUs > endUs + 250_000L) {
                            decoder!!.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            extractorDone = true
                        } else {
                            decoder!!.queueInputBuffer(inIdx, 0, sampleSize, ptsUs, 0)
                            extractor.advance()
                        }
                    }
                }

                if (pendingPcm == null && !decoderDone) {
                    val outIdx = decoder!!.dequeueOutputBuffer(decInfo, 5_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val newFmt = decoder!!.outputFormat
                            val newSr = if (newFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                newFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            } else sampleRate
                            val newCh = if (newFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                newFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                            } else channelCount
                            if (!muxerStarted && (newSr != sampleRate || newCh != channelCount)) {
                                sampleRate = newSr
                                channelCount = newCh
                                runCatching { encoder?.stop(); encoder?.release() }
                                encoder = createEncoder(sampleRate, channelCount)
                            }
                        }
                        outIdx >= 0 -> {
                            val decBuf = decoder!!.getOutputBuffer(outIdx)
                            val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            if (decBuf != null && decInfo.size > 0) {
                                val pts = decInfo.presentationTimeUs
                                if (pts in startUs..endUs) {
                                    decBuf.position(decInfo.offset)
                                    decBuf.limit(decInfo.offset + decInfo.size)
                                    val bytes = ByteArray(decInfo.size)
                                    decBuf.get(bytes)
                                    pendingPcm = bytes
                                    pendingPcmOffset = 0
                                }
                            }
                            decoder!!.releaseOutputBuffer(outIdx, false)
                            if (isEos) decoderDone = true
                        }
                    }
                }

                if (pendingPcm != null) {
                    val encInIdx = encoder!!.dequeueInputBuffer(5_000L)
                    if (encInIdx >= 0) {
                        val encInBuf = encoder!!.getInputBuffer(encInIdx)!!
                        encInBuf.clear()
                        val data = pendingPcm!!
                        val chunk = (data.size - pendingPcmOffset).coerceAtMost(encInBuf.capacity())
                        encInBuf.put(data, pendingPcmOffset, chunk)
                        encoder!!.queueInputBuffer(encInIdx, 0, chunk, nextOutPtsUs, 0)
                        val bytesPerSample = channelCount * 2
                        val frameSamples = chunk / bytesPerSample.coerceAtLeast(1)
                        nextOutPtsUs += (frameSamples * 1_000_000L) / sampleRate.coerceAtLeast(8000)
                        pendingPcmOffset += chunk
                        if (pendingPcmOffset >= data.size) {
                            pendingPcm = null
                        }
                    }
                } else if (decoderDone) {
                    val encInIdx = encoder!!.dequeueInputBuffer(5_000L)
                    if (encInIdx >= 0) {
                        encoder!!.queueInputBuffer(encInIdx, 0, 0, nextOutPtsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    }
                }

                var drain = true
                while (drain) {
                    val encOutIdx = encoder!!.dequeueOutputBuffer(encInfo, 2_000L)
                    when {
                        encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                muxerTrackIdx = muxer!!.addTrack(encoder!!.outputFormat)
                                muxer!!.start()
                                muxerStarted = true
                            }
                        }
                        encOutIdx >= 0 -> {
                            val encOutBuf = encoder!!.getOutputBuffer(encOutIdx)
                            if (encOutBuf != null && encInfo.size > 0 && muxerStarted &&
                                (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                            ) {
                                encOutBuf.position(encInfo.offset)
                                encOutBuf.limit(encInfo.offset + encInfo.size)
                                muxer!!.writeSampleData(muxerTrackIdx, encOutBuf, encInfo)
                            }
                            encoder!!.releaseOutputBuffer(encOutIdx, false)
                            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                encoderDone = true
                                drain = false
                            }
                        }
                        else -> drain = false
                    }
                }
            }
            muxerStarted
        }.getOrDefault(false).also {
            runCatching { extractor.release() }
            runCatching { decoder?.stop(); decoder?.release() }
            runCatching { encoder?.stop(); encoder?.release() }
            runCatching { muxer?.stop(); muxer?.release() }
        }
    }

    suspend fun extractAudioFromVideo(
        context: Context,
        videoUri: String,
        title: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = title.replace(Regex("[^a-zA-Z0-9._ -]"), "_").take(40).ifBlank { "Extracted_Audio" }
            val extractor = MediaExtractor()
            var muxed = false
            var outMime = "audio/mp4"
            var outExt = "m4a"
            var tempOut: File? = null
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
                val isWebmAudio = mime.contains("opus") || mime.contains("vorbis")
                val outFormat = if (isWebmAudio) {
                    outMime = "audio/webm"
                    outExt = "webm"
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
                } else {
                    outMime = "audio/mp4"
                    outExt = "m4a"
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
                }
                val file = File(context.cacheDir, "${safeName}_${System.currentTimeMillis()}.$outExt")
                tempOut = file
                val muxer = MediaMuxer(file.absolutePath, outFormat)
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
                muxed = file.length() > 0L
            } finally {
                runCatching { extractor.release() }
            }
            val finalFile = tempOut ?: error("Failed to initialize audio output")
            if (!muxed) {
                finalFile.delete()
                error("Audio extraction produced an empty file.")
            }
            val saved = insertAudioToMediaStore(context, finalFile, "$safeName (Audio)", outMime, outExt)
            finalFile.delete()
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
    private fun vaultDir(context: Context): File = File(context.filesDir, "private_vault").apply {
        mkdirs()
        runCatching {
            val noMedia = File(this, ".nomedia")
            if (!noMedia.exists()) noMedia.createNewFile()
        }
    }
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

    fun hashPin(pin: String, salt: String = "SHUJAL_PRIVATE_VAULT_V1"): String {
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest("$salt|${pin.trim()}".toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun verifyPin(pin: String, storedHash: String): Boolean {
        if (pin.isBlank() || storedHash.isBlank()) return false
        return MessageDigest.isEqual(
            hashPin(pin).toByteArray(Charsets.UTF_8),
            storedHash.toByteArray(Charsets.UTF_8)
        )
    }
}
