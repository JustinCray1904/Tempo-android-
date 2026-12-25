package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.lyrics.LyricsSource
import com.example.data.lyrics.TrackLyrics
import com.example.ui.theme.LocalTempoPalette
import kotlin.math.abs

@Composable
fun NowPlayingLyricsCard(
    lyrics: TrackLyrics?,
    isLoading: Boolean,
    positionMs: Long,
    accentColor: Color,
    onSeek: (Long) -> Unit,
    onClose: () -> Unit,
    onClearLyrics: () -> Unit,
    onOpenSearchDialog: () -> Unit,
    onRetrySearch: () -> Unit,
    hasSeenMissingLyricsPrompt: Boolean = true,
    onPickLyricsFile: () -> Unit = {},
    onDismissMissingLyricsPrompt: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = LocalTempoPalette.current
    val listState = rememberLazyListState()

    val cleanLines = remember(lyrics?.lines) {
        lyrics?.lines?.filterNot { it.text.trim().equals("null", ignoreCase = true) }.orEmpty()
    }
    val hasLyrics = !isLoading && lyrics != null && cleanLines.isNotEmpty()

    // Determine current active lyric line for synced lyrics
    val activeIndex = remember(positionMs, lyrics?.isSynced, cleanLines) {
        if (lyrics == null || !lyrics.isSynced || cleanLines.isEmpty()) -1
        else {
            val idx = cleanLines.indexOfLast { it.timeMs <= positionMs }
            if (idx >= 0) idx else 0
        }
    }

    // Smooth auto-scroll keeping the active line comfortably centered
    LaunchedEffect(activeIndex, hasLyrics) {
        if (hasLyrics && activeIndex >= 0) {
            val viewportH = listState.layoutInfo.viewportEndOffset - listState.layoutInfo.viewportStartOffset
            val centerOffset = if (viewportH > 0) -(viewportH / 3) else 0
            listState.animateScrollToItem(index = activeIndex, scrollOffset = centerOffset)
        }
    }

    if (!hasLyrics) {
        // Clean frosted empty / loading card across Light, Dark, and Glass themes
        val cardColor = when {
            palette.isLiquidGlass -> Color.Black.copy(alpha = 0.24f)
            palette.isLight -> palette.sheetSurface.copy(alpha = 0.90f)
            else -> palette.sheetSurface.copy(alpha = 0.84f)
        }
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = cardColor,
            border = BorderStroke(0.75.dp, palette.cardBorderBrush()),
            shadowElevation = if (palette.isLight) 6.dp else 0.dp,
            modifier = modifier
                .fillMaxSize()
                .testTag("now_playing_lyrics_card")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                LyricsControlsHeader(
                    lyrics = lyrics,
                    isLoading = isLoading,
                    accentColor = accentColor,
                    onClearLyrics = onClearLyrics,
                    onRetrySearch = onRetrySearch,
                    onOpenSearchDialog = onOpenSearchDialog,
                    onClose = onClose
                )

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    if (isLoading) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(
                                color = accentColor,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = "Finding lyrics online...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.inkSecondary
                            )
                        }
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.TextFields,
                                contentDescription = null,
                                tint = palette.inkMuted,
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = if (!hasSeenMissingLyricsPrompt) "Add Lyrics Offline" else "No Lyrics Yet",
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.inkPrimary
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Pick a local .lrc/.txt file or search online once — Tempo saves it encrypted offline.",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.inkSecondary,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                FilledTonalButton(
                                    onClick = {
                                        onDismissMissingLyricsPrompt()
                                        onPickLyricsFile()
                                    },
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = palette.surfaceHigh,
                                        contentColor = palette.inkPrimary
                                    ),
                                    modifier = Modifier.testTag("lyrics_pick_file_button")
                                ) {
                                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Pick File")
                                }
                                FilledTonalButton(
                                    onClick = {
                                        onDismissMissingLyricsPrompt()
                                        onRetrySearch()
                                    },
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = accentColor.copy(alpha = 0.22f),
                                        contentColor = accentColor
                                    ),
                                    modifier = Modifier.testTag("lyrics_search_online_button")
                                ) {
                                    Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Search Online")
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = onOpenSearchDialog) {
                                Text("Edit Title / Artist Query", color = palette.inkSecondary)
                            }
                        }
                    }
                }
            }
        }
        return
    }

    // Active Lyrics: NO box, NO card, NO border — bold floating text directly over blurred artwork + liquid blobs
    val isSynced = lyrics!!.isSynced
    val baseInk = if (palette.isLight) palette.inkPrimary else Color.White

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("now_playing_lyrics_card")
    ) {
        LyricsControlsHeader(
            lyrics = lyrics,
            isLoading = false,
            accentColor = accentColor,
            onClearLyrics = onClearLyrics,
            onRetrySearch = onRetrySearch,
            onOpenSearchDialog = onOpenSearchDialog,
            onClose = onClose
        )

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = 64.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            0.14f to Color.Black,
                            0.84f to Color.Black,
                            1.0f to Color.Transparent
                        ),
                        blendMode = BlendMode.DstIn
                    )
                }
                .testTag("lyrics_list")
        ) {
            itemsIndexed(cleanLines) { index, line ->
                val isCurrent = isSynced && index == activeIndex
                val distance = if (isSynced && activeIndex >= 0) abs(index - activeIndex) else 0
                val targetAlpha = when {
                    !isSynced -> 0.90f
                    distance == 0 -> 1.0f
                    distance == 1 -> 0.58f
                    distance == 2 -> 0.40f
                    else -> 0.28f
                }
                val lineAlpha by animateFloatAsState(
                    targetValue = targetAlpha,
                    animationSpec = tween(200),
                    label = "lyric_alpha_$index"
                )
                val lineScale by animateFloatAsState(
                    targetValue = if (isCurrent) 1.04f else 1.0f,
                    animationSpec = tween(200),
                    label = "lyric_scale_$index"
                )
                val textColor by animateColorAsState(
                    targetValue = baseInk,
                    animationSpec = tween(200),
                    label = "lyric_color_$index"
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = line.timeMs >= 0L) {
                            if (line.timeMs >= 0L) onSeek(line.timeMs)
                        }
                        .padding(start = 4.dp, end = 22.dp, top = if (isCurrent) 10.dp else 7.dp, bottom = if (isCurrent) 10.dp else 7.dp)
                        .graphicsLayer {
                            transformOrigin = TransformOrigin(0f, 0.5f)
                            scaleX = lineScale
                            scaleY = lineScale
                            alpha = lineAlpha
                        }
                ) {
                    Text(
                        text = line.text.ifBlank { "• • •" },
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = if (isCurrent) 22.sp else 20.sp,
                            lineHeight = if (isCurrent) 30.sp else 28.sp,
                            letterSpacing = (-0.2).sp
                        ),
                        softWrap = true,
                        color = textColor,
                        textAlign = TextAlign.Start
                    )
                }
            }
        }
    }
}

@Composable
private fun LyricsControlsHeader(
    lyrics: TrackLyrics?,
    isLoading: Boolean,
    accentColor: Color,
    onClearLyrics: () -> Unit,
    onRetrySearch: () -> Unit,
    onOpenSearchDialog: () -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalTempoPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        val badgeIcon = when {
            lyrics?.isSynced == true -> Icons.Rounded.GraphicEq
            lyrics != null -> Icons.Rounded.TextFields
            else -> Icons.Rounded.Search
        }
        val badgeText = when {
            lyrics?.isSynced == true && lyrics.isApproximate -> "Synced Lyrics • Approx timing"
            lyrics?.isSynced == true -> "Synced Lyrics"
            lyrics?.source == LyricsSource.CACHED_OFFLINE -> "Offline Lyrics"
            lyrics != null && lyrics.isApproximate -> "Plain Lyrics • Approx"
            lyrics != null -> "Plain Lyrics"
            isLoading -> "Searching..."
            else -> "Lyrics"
        }
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(if (palette.isLight) accentColor.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.12f))
                .padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = badgeIcon,
                    contentDescription = null,
                    tint = if (palette.isLight) accentColor else Color.White.copy(alpha = 0.92f),
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (palette.isLight) accentColor else Color.White.copy(alpha = 0.92f)
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (lyrics != null) {
                IconButton(
                    onClick = onClearLyrics,
                    modifier = Modifier.testTag("clear_lyrics_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Clear lyrics",
                        tint = palette.inkSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            IconButton(
                onClick = onRetrySearch,
                modifier = Modifier.testTag("retry_lyrics_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Retry lyrics fetch",
                    tint = palette.inkSecondary,
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(
                onClick = onOpenSearchDialog,
                modifier = Modifier.testTag("try_again_lyrics_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "Search / Edit lyrics query",
                    tint = if (palette.isLight) accentColor else Color.White.copy(alpha = 0.92f),
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier.testTag("close_lyrics_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close lyrics",
                    tint = palette.inkPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun LyricsSearchDialog(
    initialTitle: String,
    initialArtist: String,
    onDismiss: () -> Unit,
    onConfirm: (artist: String, title: String) -> Unit
) {
    val palette = LocalTempoPalette.current
    var title by remember { mutableStateOf(initialTitle) }
    var artist by remember { mutableStateOf(initialArtist) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Find Lyrics",
                style = MaterialTheme.typography.headlineSmall,
                color = palette.inkPrimary
            )
        },
        text = {
            Column {
                Text(
                    text = "If the wrong lyrics were returned, adjust the title or artist name below to search again on LRCLIB.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.inkSecondary
                )
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Track Title") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = palette.inkPrimary,
                        unfocusedTextColor = palette.inkPrimary,
                        focusedBorderColor = palette.primary,
                        unfocusedBorderColor = palette.border
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = artist,
                    onValueChange = { artist = it },
                    label = { Text("Artist Name") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = palette.inkPrimary,
                        unfocusedTextColor = palette.inkPrimary,
                        focusedBorderColor = palette.primary,
                        unfocusedBorderColor = palette.border
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            FilledTonalButton(
                onClick = {
                    onConfirm(artist.trim(), title.trim())
                    onDismiss()
                },
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = palette.primary,
                    contentColor = palette.onPrimary
                )
            ) {
                Text("Search")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = palette.inkSecondary)
            }
        },
        containerColor = palette.sheetSurface
    )
}
