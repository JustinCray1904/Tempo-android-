package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.Check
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.lyrics.LyricLine
import com.example.data.lyrics.LyricsSource
import com.example.data.lyrics.TrackLyrics
import com.example.ui.theme.LocalTempoPalette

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

    // Determine current active lyric line for synced lyrics
    val activeIndex = remember(positionMs, lyrics) {
        if (lyrics == null || !lyrics.isSynced || lyrics.lines.isEmpty()) -1
        else {
            val idx = lyrics.lines.indexOfLast { it.timeMs <= positionMs }
            if (idx >= 0) idx else 0
        }
    }

    // Smooth auto-scroll to keep the active line centered
    LaunchedEffect(activeIndex) {
        if (activeIndex >= 0) {
            val scrollTarget = (activeIndex - 2).coerceAtLeast(0)
            listState.animateScrollToItem(scrollTarget)
        }
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = if (palette.isLight) Color.White.copy(alpha = 0.82f)
        else Color.Black.copy(alpha = 0.76f),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            palette.cardBorderBrush(accentColor.copy(alpha = 0.40f))
        ),
        modifier = modifier
            .fillMaxSize()
            .testTag("now_playing_lyrics_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            // Top Controls Bar: Badges, Clear, Try Again, and Close
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val badgeIcon = when {
                        lyrics?.isSynced == true -> Icons.Rounded.GraphicEq
                        lyrics != null -> Icons.Rounded.TextFields
                        else -> Icons.Rounded.Search
                    }
                    val badgeText = when {
                        lyrics?.isSynced == true -> "Synced Lyrics"
                        lyrics?.source == LyricsSource.CACHED_OFFLINE -> "Offline Lyrics"
                        lyrics != null -> "Plain Lyrics"
                        isLoading -> "Searching..."
                        else -> "Lyrics"
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(accentColor.copy(alpha = 0.18f))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = badgeIcon,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = accentColor
                            )
                        }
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
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = onOpenSearchDialog,
                        modifier = Modifier.testTag("try_again_lyrics_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search / Try again",
                            tint = accentColor,
                            modifier = Modifier.size(18.dp)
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

            // Main Content Area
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
                            text = "Finding lyrics on online database...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.inkSecondary
                        )
                    }
                } else if (lyrics == null || lyrics.lines.isEmpty()) {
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
                                    containerColor = palette.surfaceRaised,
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
                } else {
                    // Synced or plain lyrics scrolling list
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("lyrics_list")
                    ) {
                        itemsIndexed(lyrics.lines) { index, line ->
                            val isCurrent = index == activeIndex
                            val lineAlpha by animateFloatAsState(
                                targetValue = if (isCurrent) 1f else 0.42f,
                                animationSpec = tween(220),
                                label = "lyric_alpha_$index"
                            )
                            val lineScale by animateFloatAsState(
                                targetValue = if (isCurrent) 1.05f else 1.0f,
                                animationSpec = tween(220),
                                label = "lyric_scale_$index"
                            )
                            val textColor by animateColorAsState(
                                targetValue = if (isCurrent) accentColor else palette.inkPrimary,
                                animationSpec = tween(220),
                                label = "lyric_color_$index"
                            )

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = if (isCurrent) 10.dp else 6.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        if (line.timeMs >= 0L) onSeek(line.timeMs)
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                    .graphicsLayer {
                                        scaleX = lineScale
                                        scaleY = lineScale
                                        alpha = lineAlpha
                                    }
                            ) {
                                Text(
                                    text = line.text.ifBlank { "• • •" },
                                    style = if (isCurrent) {
                                        MaterialTheme.typography.headlineSmall.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 21.sp,
                                            lineHeight = 28.sp
                                        )
                                    } else {
                                        MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Normal,
                                            fontSize = 17.sp,
                                            lineHeight = 24.sp
                                        )
                                    },
                                    color = textColor,
                                    textAlign = TextAlign.Start
                                )
                            }
                        }
                    }
                }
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
