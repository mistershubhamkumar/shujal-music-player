package com.example.ui.components

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.model.LyricsData
import com.example.model.LyricsSourceMode
import com.example.model.Track
import com.example.ui.AsyncLoadState

@Composable
fun SyncedLyricsDisplay(
    track: Track,
    positionMs: Long,
    lyricsState: AsyncLoadState<LyricsData>,
    lyricsSourceMode: LyricsSourceMode = LyricsSourceMode.GENIUS,
    onSelectLyricsSource: (LyricsSourceMode) -> Unit = {},
    onRetryFetch: () -> Unit,
    onPickLrcFile: () -> Unit,
    onOpenManualEditor: () -> Unit,
    onSeekToLine: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val surface = MaterialTheme.colorScheme.surface
    val onSurface = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val listState = rememberLazyListState()

    val successData = (lyricsState as? AsyncLoadState.Success)?.data
    var preferWebPageView by remember(track.id, lyricsSourceMode) { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.verticalGradient(
                    listOf(
                        surface.copy(alpha = 0.92f),
                        primary.copy(alpha = 0.08f),
                        surface.copy(alpha = 0.94f)
                    )
                )
            )
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(24.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("synced_lyrics_display")
    ) {
        // Header with Track Meta + .LRC import + Manual Edit
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.Lyrics, contentDescription = null, tint = primary, modifier = Modifier.size(18.dp))
                Column {
                    Text(
                        text = when {
                            successData?.syncedLines?.isNotEmpty() == true -> "Synced LRC Lyrics"
                            !successData?.sourceName.isNullOrBlank() -> successData!!.sourceName
                            lyricsSourceMode == LyricsSourceMode.GENIUS -> "Genius.com Lyrics"
                            else -> "Lyrics"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.labelSmall,
                        color = muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = onPickLrcFile,
                    contentPadding = PaddingValues(horizontal = 6.dp),
                    modifier = Modifier.testTag("pick_lrc_button")
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = "Load LRC file", modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("LRC", style = MaterialTheme.typography.labelMedium)
                }
                IconButton(
                    onClick = onOpenManualEditor,
                    modifier = Modifier.size(36.dp).testTag("edit_lyrics_button")
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = "Edit lyrics", modifier = Modifier.size(18.dp))
                }
            }
        }

        // Source Selector Bar: Genius.com | Synced LRC | Web View toggle
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LyricsSourcePill(
                label = "Genius.com",
                selected = lyricsSourceMode == LyricsSourceMode.GENIUS,
                accentColor = Color(0xFFFACC15),
                onClick = { onSelectLyricsSource(LyricsSourceMode.GENIUS) },
                modifier = Modifier.testTag("lyrics_source_genius")
            )
            LyricsSourcePill(
                label = "Synced LRC",
                selected = lyricsSourceMode == LyricsSourceMode.SYNCED_LRC,
                accentColor = primary,
                onClick = { onSelectLyricsSource(LyricsSourceMode.SYNCED_LRC) },
                modifier = Modifier.testTag("lyrics_source_lrc")
            )
            if (!successData?.sourceUrl.isNullOrBlank() && successData?.plainLyrics?.isNotBlank() == true) {
                Spacer(Modifier.weight(1f))
                LyricsSourcePill(
                    label = if (preferWebPageView) "Clean Text" else "Genius Web",
                    selected = preferWebPageView,
                    accentColor = secondary,
                    leadingIcon = Icons.Rounded.Language,
                    onClick = { preferWebPageView = !preferWebPageView },
                    modifier = Modifier.testTag("lyrics_toggle_web")
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        when (lyricsState) {
            is AsyncLoadState.Loading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(34.dp))
                        Text(
                            text = if (lyricsSourceMode == LyricsSourceMode.GENIUS) {
                                "Fetching lyrics from Genius.com..."
                            } else {
                                "Fetching synced LRC lyrics..."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = muted
                        )
                    }
                }
            }

            is AsyncLoadState.Error -> {
                Column(
                    modifier = Modifier.fillMaxSize().padding(12.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = lyricsState.message,
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                        color = muted
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = onRetryFetch) {
                            Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Retry")
                        }
                        OutlinedButton(onClick = onPickLrcFile) {
                            Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Load .LRC")
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = onOpenManualEditor) {
                        Text("Paste Lyrics Manually")
                    }
                }
            }

            is AsyncLoadState.Success -> {
                val data = lyricsState.data
                val showGeniusWeb = !data.sourceUrl.isNullOrBlank() &&
                    (preferWebPageView || (data.plainLyrics.isBlank() && data.syncedLines.isEmpty()))

                if (showGeniusWeb && data.sourceUrl != null) {
                    GeniusWebLyricsView(
                        url = data.sourceUrl,
                        showTokenHint = data.sourceName.contains("Add Token", ignoreCase = true),
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (data.syncedLines.isNotEmpty()) {
                    val activeIdx = data.syncedLines.indexOfLast { it.timeMs <= positionMs }
                    LaunchedEffect(activeIdx, data.trackKey) {
                        val scrollTarget = if (activeIdx >= 0) (activeIdx - 2).coerceAtLeast(0) else 0
                        runCatching { listState.animateScrollToItem(scrollTarget) }
                    }

                    // Prelude dots before the first lyric starts
                    if (activeIdx < 0 && data.syncedLines.first().timeMs > 1500L) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            repeat(3) { idx ->
                                Box(
                                    modifier = Modifier
                                        .padding(horizontal = 4.dp)
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(primary.copy(alpha = if ((positionMs / 450L) % 3 == idx.toLong()) 1f else 0.3f))
                                )
                            }
                        }
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(data.syncedLines, key = { i, l -> "${i}_${l.timeMs}" }) { idx, line ->
                            val isActive = idx == activeIdx
                            val isPast = idx < activeIdx
                            val nextTimeMs = data.syncedLines.getOrNull(idx + 1)?.timeMs ?: (line.timeMs + 4500L)
                            val lineSpan = (nextTimeMs - line.timeMs).coerceAtLeast(600L)
                            val lineProgress = if (isActive) {
                                ((positionMs - line.timeMs).toFloat() / lineSpan.toFloat()).coerceIn(0f, 1f)
                            } else 0f

                            val targetColor by animateColorAsState(
                                targetValue = when {
                                    isActive -> onSurface
                                    isPast -> muted.copy(alpha = 0.45f)
                                    else -> muted.copy(alpha = 0.65f)
                                },
                                label = "lyric_color"
                            )
                            val targetScale by animateFloatAsState(
                                targetValue = if (isActive) 1.03f else 0.97f,
                                animationSpec = spring(stiffness = Spring.StiffnessLow),
                                label = "lyric_scale"
                            )

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer {
                                        scaleX = targetScale
                                        scaleY = targetScale
                                    }
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (isActive) primary.copy(alpha = 0.14f) else Color.Transparent)
                                    .clickable { onSeekToLine(line.timeMs) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .alpha(if (isActive) 1f else 0.72f)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (isActive) {
                                        Box(
                                            modifier = Modifier
                                                .width(4.dp)
                                                .height(22.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(Brush.verticalGradient(listOf(primary, secondary)))
                                        )
                                    }
                                    Text(
                                        text = line.text,
                                        style = if (isActive) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge,
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                        color = targetColor,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = formatTimeMs(line.timeMs),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isActive) primary else muted.copy(alpha = 0.45f)
                                    )
                                }

                                if (isActive) {
                                    Spacer(Modifier.height(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(3.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(primary.copy(alpha = 0.2f))
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxHeight()
                                                .fillMaxWidth(lineProgress.coerceAtLeast(0.05f))
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(Brush.horizontalGradient(listOf(primary, secondary)))
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val lines = remember(data.plainLyrics) {
                        data.plainLyrics.ifBlank { "No lyrics stored yet." }.lines()
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(lines) { _, rawLine ->
                            val trimmed = rawLine.trim()
                            when {
                                trimmed.isEmpty() -> Spacer(Modifier.height(6.dp))
                                trimmed.startsWith("[") && trimmed.endsWith("]") && trimmed.length <= 42 -> {
                                    Box(
                                        modifier = Modifier
                                            .padding(top = 6.dp, bottom = 2.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(primary.copy(alpha = 0.16f))
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = trimmed.removePrefix("[").removeSuffix("]"),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = primary
                                        )
                                    }
                                }
                                else -> {
                                    Text(
                                        text = trimmed,
                                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 25.sp),
                                        color = onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }

            AsyncLoadState.Idle -> Unit
        }
    }
}

@Composable
private fun LyricsSourcePill(
    label: String,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) accentColor.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .border(
                width = 1.dp,
                color = if (selected) accentColor.copy(alpha = 0.72f) else Color.White.copy(alpha = 0.14f),
                shape = RoundedCornerShape(999.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = if (selected) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(13.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun GeniusWebLyricsView(
    url: String,
    showTokenHint: Boolean,
    modifier: Modifier = Modifier
) {
    var loading by remember(url) { mutableStateOf(true) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (showTokenHint) {
            Text(
                text = "Add GENIUS_ACCESS_TOKEN in AI Studio Secrets for direct text lyrics. Showing live Genius.com page below:",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF10131C))
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val host = request?.url?.host.orEmpty().lowercase()
                                return !(host == "genius.com" || host.endsWith(".genius.com"))
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                loading = false
                            }
                        }
                        loadUrl(url)
                    }
                },
                update = { webView ->
                    if (webView.url != url) {
                        loading = true
                        webView.loadUrl(url)
                    }
                }
            )
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center).size(28.dp)
                )
            }
        }
    }
}
