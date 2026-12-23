package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.VideoItem
import com.example.data.model.formatDuration
import com.example.data.model.formatFileSize
import com.example.ui.motion.tempoPressScale
import com.example.ui.theme.LocalTempoPalette
import com.example.ui.theme.MonoBadgeStyle

private enum class VideoSortMode(val label: String) {
    NEWEST("Newest"),
    NAME("Name"),
    DURATION("Duration")
}

@Composable
fun VideosScreen(
    videos: List<VideoItem>,
    bottomContentPadding: Dp,
    isPartialVideoPermission: Boolean = false,
    onPickVideosPhotoPicker: () -> Unit,
    onPickVideosFiles: () -> Unit,
    onScanVideos: () -> Unit = {},
    onLoadThumbnailUri: suspend (String) -> String? = { null },
    onPlayVideo: (VideoItem) -> Unit,
    onDeleteVideo: (String) -> Unit
) {
    val palette = LocalTempoPalette.current
    var searchQuery by remember { mutableStateOf("") }
    var sortMode by remember { mutableStateOf(VideoSortMode.NEWEST) }
    var searchOpen by remember { mutableStateOf(false) }

    val filteredVideos = remember(videos, searchQuery, sortMode) {
        val q = searchQuery.trim().lowercase()
        val matched = if (q.isEmpty()) videos else videos.filter {
            it.title.lowercase().contains(q)
        }
        when (sortMode) {
            VideoSortMode.NEWEST -> matched.sortedByDescending { it.addedAt }
            VideoSortMode.NAME -> matched.sortedBy { it.title.lowercase() }
            VideoSortMode.DURATION -> matched.sortedByDescending { it.durationMs }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Videos", style = MaterialTheme.typography.displaySmall, color = palette.inkPrimary)
                Text(
                    text = if (videos.isEmpty()) "Unified Media3 player • Clean audio"
                    else "${videos.size} local ${if (videos.size == 1) "video" else "videos"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.inkMuted
                )
            }
            if (videos.isNotEmpty()) {
                IconButton(
                    onClick = {
                        searchOpen = !searchOpen
                        if (!searchOpen) searchQuery = ""
                    },
                    modifier = Modifier.testTag("search_videos_button")
                ) {
                    Icon(
                        imageVector = if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                        contentDescription = if (searchOpen) "Close search" else "Search videos",
                        tint = if (searchOpen) palette.secondary else palette.inkPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            IconButton(
                onClick = onScanVideos,
                modifier = Modifier.testTag("scan_videos_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Scan device videos",
                    tint = palette.inkPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
            IconButton(
                onClick = onPickVideosPhotoPicker,
                modifier = Modifier.testTag("add_video_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Add videos",
                    tint = palette.secondary,
                    modifier = Modifier.size(26.dp)
                )
            }
        }

        AnimatedVisibility(visible = searchOpen && videos.isNotEmpty()) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search videos…", color = palette.inkMuted) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = palette.inkMuted) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Close, "Clear search", tint = palette.inkMuted)
                        }
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.secondary,
                    unfocusedBorderColor = palette.border,
                    focusedTextColor = palette.inkPrimary,
                    unfocusedTextColor = palette.inkPrimary,
                    focusedContainerColor = palette.surface,
                    unfocusedContainerColor = palette.surface
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag("video_search_input")
            )
        }

        if (videos.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VideoSortMode.entries.forEach { mode ->
                    val selected = sortMode == mode
                    FilterChip(
                        selected = selected,
                        onClick = { sortMode = mode },
                        label = { Text(mode.label, style = MaterialTheme.typography.labelMedium) },
                        shape = RoundedCornerShape(999.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = palette.secondaryContainer,
                            selectedLabelColor = palette.secondary,
                            containerColor = palette.surface,
                            labelColor = palette.inkSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = palette.border,
                            selectedBorderColor = palette.secondary.copy(alpha = 0.5f)
                        ),
                        modifier = Modifier.testTag("video_sort_${mode.name.lowercase()}")
                    )
                }
            }
        }

        if (isPartialVideoPermission) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = palette.secondaryContainer.copy(alpha = 0.72f),
                border = BorderStroke(1.dp, palette.secondary.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clickable(onClick = onScanVideos)
                    .testTag("partial_video_permission_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Showing selected videos only. Tap to allow more videos.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.inkPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Manage",
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.secondary
                    )
                }
            }
        }

        if (videos.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 28.dp, end = 28.dp, bottom = bottomContentPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Image(
                    painter = painterResource(R.drawable.img_empty_video_1798021021738),
                    contentDescription = "Local videos studio illustration",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(22.dp))
                )
                Spacer(Modifier.height(22.dp))
                Text(
                    text = "Watch offline videos in Tempo",
                    style = MaterialTheme.typography.headlineSmall,
                    color = palette.inkPrimary,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Scan your phone for local videos with live thumbnails, or pick individual files. Audio Mod automatically steps aside during video playback.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.inkSecondary,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(22.dp))
                Button(
                    onClick = onScanVideos,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.secondary,
                        contentColor = palette.onSecondary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .tempoPressScale()
                        .testTag("scan_videos_empty_button")
                ) {
                    Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Scan Device Videos", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onPickVideosPhotoPicker,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, palette.border),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.inkPrimary),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .tempoPressScale()
                            .testTag("pick_videos_button")
                    ) {
                        Icon(Icons.Rounded.VideoLibrary, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pick Videos", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onPickVideosFiles,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, palette.border),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.inkPrimary),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .tempoPressScale()
                            .testTag("import_video_files_button")
                    ) {
                        Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Browse Files", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        } else if (filteredVideos.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = bottomContentPadding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No videos match \"$searchQuery\"",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.inkSecondary
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 4.dp,
                    bottom = bottomContentPadding
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(filteredVideos, key = { it.id }) { video ->
                    VideoCard(
                        video = video,
                        onLoadThumbnailUri = onLoadThumbnailUri,
                        onPlay = { onPlayVideo(video) },
                        onDelete = { onDeleteVideo(video.id) },
                        modifier = Modifier.animateItem()
                    )
                }
            }
        }
    }
}

@Composable
private fun VideoCard(
    video: VideoItem,
    onLoadThumbnailUri: suspend (String) -> String?,
    onPlay: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalTempoPalette.current
    val thumbUri by produceState<String?>(initialValue = null, key1 = video.uri) {
        value = onLoadThumbnailUri(video.uri)
    }
    val progress = if (video.durationMs > 0L) {
        (video.lastPositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val qualityBadge = when {
        video.width >= 3840 || video.height >= 2160 -> "4K"
        video.width >= 1920 || video.height >= 1080 -> "1080p"
        video.width >= 1280 || video.height >= 720 -> "720p"
        video.width > 0 && video.height > 0 -> "${video.width}×${video.height}"
        else -> null
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = palette.surface,
        border = BorderStroke(1.dp, palette.cardBorderBrush()),
        modifier = modifier
            .fillMaxWidth()
            .tempoPressScale(targetScale = 0.97f)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onPlay)
            .testTag("video_card_${video.id}")
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(
                        Brush.linearGradient(listOf(Color(0xFF121820), Color(0xFF0A0A0D)))
                    )
            ) {
                if (thumbUri != null) {
                    AsyncImage(
                        model = thumbUri,
                        contentDescription = video.title,
                        contentScale = ContentScale.Crop,
                        placeholder = painterResource(R.drawable.img_empty_video_1798021021738),
                        error = painterResource(R.drawable.img_empty_video_1798021021738),
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Image(
                        painter = painterResource(R.drawable.img_empty_video_1798021021738),
                        contentDescription = video.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.58f))
                        .align(Alignment.Center),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Play video",
                        tint = palette.secondary,
                        modifier = Modifier.size(30.dp)
                    )
                }
                if (qualityBadge != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color.Black.copy(alpha = 0.72f),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp)
                    ) {
                        Text(
                            text = qualityBadge,
                            style = MonoBadgeStyle,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
                if (video.durationMs > 0L) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color.Black.copy(alpha = 0.78f),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp)
                    ) {
                        Text(
                            text = formatDuration(video.durationMs),
                            style = MonoBadgeStyle,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
                if (progress > 0.02f && progress < 0.96f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .align(Alignment.BottomStart)
                            .background(Color.White.copy(alpha = 0.22f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .height(3.dp)
                                .background(palette.secondary)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = video.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    val meta = buildList {
                        if (video.width > 0 && video.height > 0) add("${video.width}×${video.height}")
                        if (video.sizeBytes > 0L) add(formatFileSize(video.sizeBytes))
                        if (progress > 0.02f && progress < 0.96f) add("Resume ${formatDuration(video.lastPositionMs)}")
                    }.joinToString(" • ").ifEmpty { "Local video file" }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = palette.secondaryContainer
                        ) {
                            Text(
                                "CLEAN AUDIO",
                                style = MonoBadgeStyle,
                                color = palette.secondary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Remove video",
                        tint = palette.inkMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
