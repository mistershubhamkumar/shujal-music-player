package com.example.ui.screens

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.RingVolume
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.PlaylistEntity
import com.example.data.local.PlaylistTrackCrossRef
import com.example.model.Track
import com.example.model.TrackSourceType
import com.example.model.VideoItem
import com.example.pro.DetailedAudioInfo
import com.example.pro.MediaProTools
import com.example.pro.ProLicenseManager
import com.example.pro.VaultMediaItem
import com.example.ui.components.GlassCard
import com.example.ui.components.QrCodeBox
import com.example.ui.components.formatTimeMs
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToLong

@Composable
fun ProToolsScreen(
    localTracks: List<Track>,
    currentTrack: Track?,
    offlineVideos: List<VideoItem>,
    playlists: List<PlaylistEntity>,
    playlistRefs: List<PlaylistTrackCrossRef>,
    duplicates: List<List<Track>>,
    privateVaultPinHash: String,
    onSetPrivateVaultPinHash: (String) -> Unit,
    onPlayVaultTrack: (Track) -> Unit,
    onPlayVaultVideo: (VideoItem) -> Unit,
    onSetRingtone: (Track) -> Unit,
    onDeleteDuplicateTracks: (List<Track>) -> Unit,
    onImportPlaylistFromQr: (String) -> Unit = {},
    onRescanMedia: () -> Unit,
    onShowMessage: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val primary = MaterialTheme.colorScheme.primary

    // Audio Trimmer & Ringtone state
    var trimTarget by remember(currentTrack, localTracks) {
        mutableStateOf(currentTrack?.takeIf { it.isLocal } ?: localTracks.firstOrNull())
    }
    val totalDurSec = ((trimTarget?.durationMs ?: 60_000L) / 1000f).coerceAtLeast(10f)
    var trimRange by remember(trimTarget?.id) {
        mutableStateOf(0f..30f.coerceAtMost(totalDurSec))
    }
    var isWorking by remember { mutableStateOf(false) }

    // Audio Info Inspector state
    var inspectedInfo by remember { mutableStateOf<DetailedAudioInfo?>(null) }
    LaunchedEffect(trimTarget?.id) {
        val target = trimTarget ?: return@LaunchedEffect
        inspectedInfo = MediaProTools.inspectAudioMetadata(context, target.uri, target.title, target.sizeBytes)
    }

    // Video to Audio Extractor state
    var selectedVideoForAudio by remember(offlineVideos) { mutableStateOf(offlineVideos.firstOrNull()) }

    // QR Playlist Share state
    var selectedPlaylistForQr by remember(playlists) { mutableStateOf(playlists.firstOrNull()) }

    // Private PIN-Protected Vault state
    var vaultUnlocked by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var vaultItems by remember(vaultUnlocked) {
        mutableStateOf(if (vaultUnlocked) MediaProTools.loadVaultItems(context) else emptyList())
    }
    var showChangePinDialog by remember { mutableStateOf(false) }

    val vaultAudioLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                MediaProTools.importIntoVault(context, uri, isVideo = false)
                    .onSuccess {
                        vaultItems = MediaProTools.loadVaultItems(context)
                        onShowMessage("Added song to Private Vault")
                    }
                    .onFailure { onShowMessage(it.message ?: "Vault import failed") }
            }
        }
    }

    val vaultVideoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                MediaProTools.importIntoVault(context, uri, isVideo = true)
                    .onSuccess {
                        vaultItems = MediaProTools.loadVaultItems(context)
                        onShowMessage("Added video to Private Vault")
                    }
                    .onFailure { onShowMessage(it.message ?: "Vault import failed") }
            }
        }
    }

    val importQrImageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val decoded = withContext(Dispatchers.Default) {
                    runCatching {
                        val bmp = context.contentResolver.openInputStream(uri)?.use {
                            BitmapFactory.decodeStream(it)
                        } ?: return@runCatching null
                        val pixels = IntArray(bmp.width * bmp.height)
                        bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                        val source = RGBLuminanceSource(bmp.width, bmp.height, pixels)
                        val binary = BinaryBitmap(HybridBinarizer(source))
                        QRCodeReader().decode(binary).text
                    }.getOrNull()
                }
                if (decoded.isNullOrBlank()) {
                    onShowMessage("Could not read a playlist QR code from this image")
                } else {
                    onImportPlaylistFromQr(decoded)
                }
            }
        }
    }

    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = onClose, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    Text("Exclusive Pro Tools 👑", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    if (isWorking) CircularProgressIndicator(modifier = Modifier.size(22.dp))
                    else Spacer(Modifier.width(40.dp))
                }
            }

            // 1. Private Media Vault (PIN Protected)
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(if (vaultUnlocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock, contentDescription = null, tint = primary)
                            Text("Private Media Vault", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        if (vaultUnlocked) {
                            TextButton(onClick = { showChangePinDialog = true }) { Text("Change PIN") }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    if (!vaultUnlocked) {
                        val hasPin = privateVaultPinHash.isNotBlank()
                        Text(
                            if (hasPin) "Enter your 4-digit PIN to access hidden songs & videos."
                            else "Set a 4-digit PIN to protect your Private Media Folder.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = pinInput,
                            onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) pinInput = it },
                            label = { Text(if (hasPin) "Enter Vault PIN" else "Create 4-6 Digit PIN") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("vault_pin_input")
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = {
                                if (!hasPin) {
                                    if (pinInput.length < 4) {
                                        onShowMessage("PIN must be at least 4 digits")
                                    } else {
                                        onSetPrivateVaultPinHash(ProLicenseManager.hashPin(pinInput))
                                        vaultUnlocked = true
                                        pinInput = ""
                                        onShowMessage("Private Vault PIN saved & unlocked")
                                    }
                                } else if (ProLicenseManager.verifyPin(pinInput, privateVaultPinHash)) {
                                    vaultUnlocked = true
                                    pinInput = ""
                                } else {
                                    onShowMessage("Wrong PIN")
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("vault_unlock_button")
                        ) {
                            Text(if (hasPin) "Unlock Private Folder" else "Set PIN & Open Vault")
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { vaultAudioLauncher.launch(arrayOf("audio/*")) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Hide Song")
                            }
                            OutlinedButton(
                                onClick = { vaultVideoLauncher.launch(arrayOf("video/*")) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Hide Video")
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        if (vaultItems.isEmpty()) {
                            Text("No private media stored yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            vaultItems.forEach { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = (if (item.isVideo) "🎬 " else "🎵 ") + item.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = {
                                            val uriStr = Uri.fromFile(java.io.File(item.filePath)).toString()
                                            if (item.isVideo) {
                                                onPlayVaultVideo(VideoItem(id = item.id, title = item.title, uri = uriStr))
                                            } else {
                                                onPlayVaultTrack(
                                                    Track(
                                                        id = "vault_${item.id}",
                                                        title = item.title,
                                                        artist = "Private Vault",
                                                        album = "Locked Media",
                                                        uri = uriStr,
                                                        sourceType = TrackSourceType.EXTERNAL_URI
                                                    )
                                                )
                                            }
                                        },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Play private item")
                                    }
                                    IconButton(
                                        onClick = {
                                            MediaProTools.removeFromVault(context, item.id)
                                            vaultItems = MediaProTools.loadVaultItems(context)
                                        },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(Icons.Rounded.Delete, contentDescription = "Remove from vault")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2. Audio Trimmer & Ringtone Maker
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.ContentCut, contentDescription = null, tint = primary)
                        Text("Audio Trimmer & Ringtone Maker", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(6.dp))
                    if (localTracks.isEmpty()) {
                        Text("Scan local songs to trim clips or create ringtones.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(localTracks.take(15), key = { it.id }) { t ->
                                FilterChip(
                                    selected = trimTarget?.id == t.id,
                                    onClick = { trimTarget = t },
                                    label = { Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                )
                            }
                        }
                        trimTarget?.let { target ->
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Trim Range: ${formatTimeMs((trimRange.start * 1000).roundToLong())} — ${formatTimeMs((trimRange.endInclusive * 1000).roundToLong())}",
                                style = MaterialTheme.typography.labelLarge,
                                color = primary
                            )
                            RangeSlider(
                                value = trimRange,
                                onValueChange = { trimRange = it },
                                valueRange = 0f..totalDurSec
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        isWorking = true
                                        scope.launch {
                                            MediaProTools.trimAudioToMediaStore(
                                                context = context,
                                                sourceUri = target.uri,
                                                outputTitle = target.title,
                                                startMs = (trimRange.start * 1000f).roundToLong(),
                                                endMs = (trimRange.endInclusive * 1000f).roundToLong()
                                            ).onSuccess {
                                                onRescanMedia()
                                                onShowMessage(it)
                                            }.onFailure {
                                                onShowMessage(it.message ?: "Trim failed")
                                            }
                                            isWorking = false
                                        }
                                    },
                                    enabled = !isWorking,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Save Clip", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = { onSetRingtone(target) },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.RingVolume, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Ringtone", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }

            // 3. Video to Audio Extractor (MP3/M4A)
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.AudioFile, contentDescription = null, tint = primary)
                        Text("Audio Extractor (Video to Audio)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(6.dp))
                    if (offlineVideos.isEmpty()) {
                        Text("No local videos scanned yet.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(offlineVideos.take(15), key = { it.id }) { v ->
                                FilterChip(
                                    selected = selectedVideoForAudio?.id == v.id,
                                    onClick = { selectedVideoForAudio = v },
                                    label = { Text(v.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = {
                                val vid = selectedVideoForAudio ?: return@Button
                                isWorking = true
                                scope.launch {
                                    MediaProTools.extractAudioFromVideo(context, vid.uri, vid.title)
                                        .onSuccess {
                                            onRescanMedia()
                                            onShowMessage(it)
                                        }
                                        .onFailure {
                                            onShowMessage(it.message ?: "Extraction failed")
                                        }
                                    isWorking = false
                                }
                            },
                            enabled = !isWorking && selectedVideoForAudio != null,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Extract Audio Track Now")
                        }
                    }
                }
            }

            // 4. Advanced Audio Information
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Info, contentDescription = null, tint = primary)
                        Text("Advanced Audio Information", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(6.dp))
                    val info = inspectedInfo
                    if (info == null) {
                        Text("Select a local track above to inspect bitrate & codec.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text("Track: ${info.title}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text("Codec / MIME: ${info.mimeType}", style = MaterialTheme.typography.bodySmall)
                        Text("Bitrate: ${if (info.bitrateKbps > 0) "${info.bitrateKbps} kbps" else "VBR / Unknown"} • Sample Rate: ${if (info.sampleRateHz > 0) "${info.sampleRateHz} Hz" else "44100 Hz"}", style = MaterialTheme.typography.bodySmall)
                        Text("Channels: ${if (info.channels >= 2) "Stereo (${info.channels})" else "Mono"} • Size: ${"%.2f".format(info.fileSizeBytes / 1_048_576.0)} MB", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            // 5. QR Playlist Sharing & Import
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.QrCode2, contentDescription = null, tint = primary)
                            Text("QR Playlist Sharing", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = {
                                importQrImageLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                        ) {
                            Text("Scan QR Image")
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    if (playlists.isEmpty()) {
                        Text("Create a playlist in Library to generate its QR Code, or tap 'Scan QR Image' to import.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(playlists, key = { it.id }) { pl ->
                                FilterChip(
                                    selected = selectedPlaylistForQr?.id == pl.id,
                                    onClick = { selectedPlaylistForQr = pl },
                                    label = { Text(pl.name) }
                                )
                            }
                        }
                        selectedPlaylistForQr?.let { pl ->
                            val trackMap = remember(localTracks) { localTracks.associateBy { it.id } }
                            val ids = playlistRefs.filter { it.playlistId == pl.id }.map { it.trackId }
                            val payload = remember(pl.id, ids, trackMap) {
                                val arr = JSONArray()
                                ids.mapNotNull { trackMap[it] }.take(20).forEach { t ->
                                    arr.put(JSONObject().put("title", t.title).put("artist", t.artist))
                                }
                                JSONObject()
                                    .put("playlist", pl.name)
                                    .put("tracks", arr)
                                    .toString()
                            }
                            Spacer(Modifier.height(10.dp))
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                QrCodeBox(content = payload, sizeDp = 160.dp)
                                Spacer(Modifier.height(6.dp))
                                Text("${pl.name} • ${ids.size} tracks", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }

            // 6. Duplicate Media Finder
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.FindReplace, contentDescription = null, tint = primary)
                        Text("Duplicate Media Finder", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(6.dp))
                    if (duplicates.isEmpty()) {
                        Text("No duplicate audio files detected on your device.", style = MaterialTheme.typography.bodySmall, color = Color(0xFF16A34A))
                    } else {
                        Text("${duplicates.size} duplicate group(s) found:", style = MaterialTheme.typography.bodySmall)
                        duplicates.forEach { group ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "• ${group.first().title} (${group.size} copies)",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                TextButton(onClick = { onDeleteDuplicateTracks(group.drop(1)) }) {
                                    Text("Clean Extras")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showChangePinDialog) {
        var newPin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showChangePinDialog = false },
            title = { Text("Change Vault PIN") },
            text = {
                OutlinedTextField(
                    value = newPin,
                    onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) newPin = it },
                    label = { Text("New 4-6 Digit PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (newPin.length >= 4) {
                        onSetPrivateVaultPinHash(ProLicenseManager.hashPin(newPin))
                        showChangePinDialog = false
                        onShowMessage("Vault PIN updated")
                    } else {
                        onShowMessage("Enter at least 4 digits")
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showChangePinDialog = false }) { Text("Cancel") }
            }
        )
    }
}
