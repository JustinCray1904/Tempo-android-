package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.VideoItem
import com.example.data.model.VideoPlaylistSummary
import com.example.data.model.VideoSortOrder
import com.example.data.model.VideoSubTab
import com.example.data.model.formatDuration
import com.example.data.model.formatFileSize
import com.example.util.FuzzySearch
import com.example.ui.components.SearchableMultiPickerSheet
import com.example.ui.components.SelectableMediaRow
import com.example.ui.components.SlidingCapsuleControl
import com.example.ui.components.TempoBreathingEmptyEmblem
import com.example.ui.motion.LocalMotionConfig
import com.example.ui.motion.tempoPressScale
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import java.io.File
import com.example.ui.theme.LocalTempoPalette
import com.example.ui.theme.MonoBadgeStyle

@Composable
fun VideosScreen(
    subTab: VideoSubTab,
    videos: List<VideoItem>,
    videoPlaylists: List<VideoPlaylistSummary>,
    bottomContentPadding: Dp,
    isPartialVideoPermission: Boolean = false,
    isLibraryLoaded: Boolean = true,
    videosScrollIndex: Int = 0,
    videosScrollOffset: Int = 0,
    favoriteVideoIds: Set<String> = emptySet(),
    onSaveVideosScroll: (Int, Int) -> Unit = { _, _ -> },
    onSelectSubTab: (VideoSubTab) -> Unit,
    onPickVideoFolder: () -> Unit,
    onPickVideosPhotoPicker: () -> Unit,
    onPickVideosFiles: () -> Unit,
    onScanVideos: () -> Unit = {},
    onLoadThumbnailUri: suspend (String) -> String? = { null },
    onPlayVideo: (VideoItem, Boolean) -> Unit,
    onDeleteVideo: (String) -> Unit,
    onDeleteVideoFile: (VideoItem) -> Unit = { onDeleteVideo(it.id) },
    onToggleFavoriteVideo: (String) -> Unit = {},
    onShareVideo: (VideoItem) -> Unit = {},
    onPickSubtitles: (VideoItem) -> Unit = {},
    onCreateVideoPlaylist: (String, List<String>) -> Unit,
    onRenameVideoPlaylist: (Long, String) -> Unit,
    onDeleteVideoPlaylist: (Long) -> Unit,
    onAddVideosToPlaylist: (Long, List<String>) -> Unit,
    onRemoveVideoFromPlaylist: (Long, String) -> Unit
) {
    val palette = LocalTempoPalette.current
    var searchQuery by remember { mutableStateOf("") }
    var sortMode by remember { mutableStateOf(VideoSortOrder.DATE_DESC) }
    var searchOpen by remember { mutableStateOf(false) }
    var addMenuOpen by remember { mutableStateOf(false) }

    var openedFolderName by remember { mutableStateOf<String?>(null) }
    var openedPlaylistId by remember { mutableStateOf<Long?>(null) }

    var infoVideo by remember { mutableStateOf<VideoItem?>(null) }
    var addToPlaylistVideo by remember { mutableStateOf<VideoItem?>(null) }
    var deleteConfirmVideo by remember { mutableStateOf<VideoItem?>(null) }
    var createPlaylistOpen by remember { mutableStateOf(false) }
    var createPlaylistSeedIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var renamePlaylistTarget by remember { mutableStateOf<VideoPlaylistSummary?>(null) }
    var pickerForPlaylist by remember { mutableStateOf<VideoPlaylistSummary?>(null) }

    val sortedVideos by produceState(initialValue = videos, videos, searchQuery, sortMode) {
        value = withContext(Dispatchers.Default) {
            val q = searchQuery.trim()
            val matched = if (q.isEmpty()) {
                videos
            } else {
                videos.mapNotNull { video ->
                    val best = maxOf(
                        FuzzySearch.score(q, video.title),
                        FuzzySearch.score(q, video.folderName)
                    )
                    if (best > 0) video to best else null
                }
                    .sortedByDescending { it.second }
                    .map { it.first }
            }
            if (q.isNotEmpty()) {
                matched
            } else {
                when (sortMode) {
                    VideoSortOrder.NAME_ASC -> matched.sortedBy { it.title.lowercase() }
                    VideoSortOrder.DATE_DESC -> matched.sortedByDescending { it.addedAt }
                    VideoSortOrder.DURATION_DESC -> matched.sortedByDescending { it.durationMs }
                    VideoSortOrder.DURATION_ASC -> matched.sortedBy { it.durationMs }
                    VideoSortOrder.SIZE_DESC -> matched.sortedByDescending { it.sizeBytes }
                }
            }
        }
    }

    val longVideos = remember(sortedVideos) { sortedVideos.filterNot { it.isShort } }
    val shortVideos = remember(sortedVideos) { sortedVideos.filter { it.isShort } }
    val videosById = remember(videos) { videos.associateBy { it.id } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 6.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Videos", style = MaterialTheme.typography.displaySmall, color = palette.inkPrimary)
                Text(
                    text = if (videos.isEmpty()) "VLC-style offline player • No notifications"
                    else "${longVideos.size} videos • ${shortVideos.size} shorts",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.inkMuted
                )
            }

            IconButton(
                onClick = onPickVideoFolder,
                modifier = Modifier.testTag("pick_video_folder_button")
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_ui_create_new_folder),
                    contentDescription = "Add video folder",
                    tint = palette.secondary,
                    modifier = Modifier.size(22.dp)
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
                        painter = painterResource(if (searchOpen) R.drawable.ic_ui_close else R.drawable.ic_ui_search),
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
                    painter = painterResource(R.drawable.ic_ui_refresh),
                    contentDescription = "Scan device videos",
                    tint = palette.inkPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }

            Box {
                IconButton(
                    onClick = { addMenuOpen = true },
                    modifier = Modifier.testTag("add_video_button")
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_ui_add),
                        contentDescription = "Video options",
                        tint = palette.secondary,
                        modifier = Modifier.size(26.dp)
                    )
                }
                DropdownMenu(
                    expanded = addMenuOpen,
                    onDismissRequest = { addMenuOpen = false },
                    shape = RoundedCornerShape(18.dp),
                    containerColor = videoMenuContainerColor(palette),
                    border = videoMenuBorder(palette)
                ) {
                    DropdownMenuItem(
                        text = { Text("Select Video Folder", color = palette.inkPrimary) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_ui_create_new_folder), null, tint = palette.secondary) },
                        onClick = {
                            addMenuOpen = false
                            onPickVideoFolder()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Pick from Gallery", color = palette.inkPrimary) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_ui_video_library), null, tint = palette.primary) },
                        onClick = {
                            addMenuOpen = false
                            onPickVideosPhotoPicker()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Browse Video Files", color = palette.inkPrimary) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_ui_folder_open), null, tint = palette.inkSecondary) },
                        onClick = {
                            addMenuOpen = false
                            onPickVideosFiles()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("New Video Playlist", color = palette.inkPrimary) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_ui_playlist_add), null, tint = palette.secondary) },
                        onClick = {
                            addMenuOpen = false
                            createPlaylistSeedIds = emptyList()
                            createPlaylistOpen = true
                        }
                    )
                }
            }
        }

        AnimatedVisibility(visible = searchOpen && videos.isNotEmpty()) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search videos or folders…", color = palette.inkMuted) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                leadingIcon = { Icon(painterResource(R.drawable.ic_ui_search), null, tint = palette.inkMuted) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(painterResource(R.drawable.ic_ui_close), "Clear search", tint = palette.inkMuted)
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

        val motion = LocalMotionConfig.current
        val pagerState = rememberPagerState(
            initialPage = VideoSubTab.entries.indexOf(subTab),
            pageCount = { VideoSubTab.entries.size }
        )
        val hasVideoContent = !(!isLibraryLoaded && videos.isEmpty() && videoPlaylists.isEmpty()) &&
            !(videos.isEmpty() && videoPlaylists.isEmpty())
        val videoTabPagePosition = if (hasVideoContent) {
            (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                .coerceIn(0f, (VideoSubTab.entries.size - 1).toFloat())
        } else {
            VideoSubTab.entries.indexOf(subTab).toFloat()
        }

        // Swipeable capsule tabs: Videos / Shorts / Playlist
        SlidingCapsuleControl(
            options = VideoSubTab.entries.map { it.label },
            selectedIndex = VideoSubTab.entries.indexOf(subTab),
            pagePosition = videoTabPagePosition,
            onSelect = { onSelectSubTab(VideoSubTab.entries[it]) },
            accentColor = palette.secondary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            testTagPrefix = "video_tab"
        )

        if (isPartialVideoPermission) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = palette.secondaryContainer.copy(alpha = 0.72f),
                border = BorderStroke(1.dp, palette.secondary.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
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
                    Text("Manage", style = MaterialTheme.typography.labelLarge, color = palette.secondary)
                }
            }
        }

        if (!isLibraryLoaded && videos.isEmpty() && videoPlaylists.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(bottom = bottomContentPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    color = palette.secondary,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(30.dp)
                )
            }
        } else if (videos.isEmpty() && videoPlaylists.isEmpty()) {
            VideosEmptyState(
                bottomContentPadding = bottomContentPadding,
                onScanVideos = onScanVideos,
                onPickFolder = onPickVideoFolder,
                onPickVideosPhotoPicker = onPickVideosPhotoPicker,
                onPickVideosFiles = onPickVideosFiles
            )
        } else {
            val tabAnimMs = motion.tabTransitionDurationMs
            LaunchedEffect(subTab, tabAnimMs) {
                val targetPage = VideoSubTab.entries.indexOf(subTab)
                if (pagerState.currentPage != targetPage) {
                    if (tabAnimMs <= 0) {
                        pagerState.scrollToPage(targetPage)
                    } else {
                        pagerState.animateScrollToPage(
                            page = targetPage,
                            animationSpec = tween(durationMillis = tabAnimMs, easing = FastOutSlowInEasing)
                        )
                    }
                }
            }
            LaunchedEffect(pagerState.settledPage) {
                val settledTab = VideoSubTab.entries[pagerState.settledPage]
                if (settledTab != subTab) {
                    onSelectSubTab(settledTab)
                }
            }

            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                flingBehavior = PagerDefaults.flingBehavior(
                    state = pagerState,
                    snapAnimationSpec = tween(
                        durationMillis = tabAnimMs.coerceAtLeast(1),
                        easing = FastOutSlowInEasing
                    )
                ),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("video_subtab_pager")
            ) { page ->
                when (VideoSubTab.entries[page]) {
                    VideoSubTab.VIDEOS -> {
                        VideosFolderOrGridPage(
                            videos = longVideos,
                            favoriteVideoIds = favoriteVideoIds,
                            openedFolderName = openedFolderName,
                            sortMode = sortMode,
                            onChangeSortMode = { sortMode = it },
                            bottomContentPadding = bottomContentPadding,
                            initialScrollIndex = videosScrollIndex,
                            initialScrollOffset = videosScrollOffset,
                            onSaveScroll = onSaveVideosScroll,
                            onOpenFolder = { openedFolderName = it },
                            onCloseFolder = { openedFolderName = null },
                            onLoadThumbnailUri = onLoadThumbnailUri,
                            onPlayVideo = onPlayVideo,
                            onAddToPlaylist = { addToPlaylistVideo = it },
                            onToggleFavorite = onToggleFavoriteVideo,
                            onPickSubtitles = onPickSubtitles,
                            onShareVideo = onShareVideo,
                            onShowInfo = { infoVideo = it },
                            onDeleteVideo = { vid -> deleteConfirmVideo = vid }
                        )
                    }
                    VideoSubTab.SHORTS -> {
                        ShortsGridPage(
                            shorts = shortVideos,
                            favoriteVideoIds = favoriteVideoIds,
                            sortMode = sortMode,
                            onChangeSortMode = { sortMode = it },
                            bottomContentPadding = bottomContentPadding,
                            onLoadThumbnailUri = onLoadThumbnailUri,
                            onPlayVideo = onPlayVideo,
                            onAddToPlaylist = { addToPlaylistVideo = it },
                            onToggleFavorite = onToggleFavoriteVideo,
                            onPickSubtitles = onPickSubtitles,
                            onShareVideo = onShareVideo,
                            onShowInfo = { infoVideo = it },
                            onDeleteVideo = { vid -> deleteConfirmVideo = vid },
                            onPickFolder = onPickVideoFolder
                        )
                    }
                    VideoSubTab.PLAYLIST -> {
                        VideoPlaylistsPage(
                            playlists = videoPlaylists,
                            videosById = videosById,
                            favoriteVideoIds = favoriteVideoIds,
                            openedPlaylistId = openedPlaylistId,
                            bottomContentPadding = bottomContentPadding,
                            onOpenPlaylist = { openedPlaylistId = it },
                            onClosePlaylist = { openedPlaylistId = null },
                            onCreatePlaylist = {
                                createPlaylistSeedIds = emptyList()
                                createPlaylistOpen = true
                            },
                            onRenamePlaylist = { renamePlaylistTarget = it },
                            onDeletePlaylist = { pl ->
                                if (openedPlaylistId == pl.id) openedPlaylistId = null
                                onDeleteVideoPlaylist(pl.id)
                            },
                            onRequestAddVideos = { pl -> pickerForPlaylist = pl },
                            onRemoveVideoFromPlaylist = onRemoveVideoFromPlaylist,
                            onToggleFavorite = onToggleFavoriteVideo,
                            onPickSubtitles = onPickSubtitles,
                            onShareVideo = onShareVideo,
                            onLoadThumbnailUri = onLoadThumbnailUri,
                            onPlayVideo = onPlayVideo,
                            onShowInfo = { infoVideo = it }
                        )
                    }
                }
            }
        }
    }

    // Video Info Dialog
    infoVideo?.let { vid ->
        AlertDialog(
            onDismissRequest = { infoVideo = null },
            containerColor = palette.sheetSurface,
            title = {
                Text(vid.title, style = MaterialTheme.typography.titleMedium, color = palette.inkPrimary, maxLines = 2)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    VideoDetailRow("Folder", vid.folderName.ifBlank { "Device" })
                    VideoDetailRow("Duration", formatDuration(vid.durationMs))
                    VideoDetailRow("Quality", if (vid.width > 0 && vid.height > 0) "${vid.qualityBadge} (${vid.width}×${vid.height})" else vid.qualityBadge)
                    if (vid.sizeBytes > 0L) VideoDetailRow("File Size", formatFileSize(vid.sizeBytes))
                    VideoDetailRow("Category", if (vid.isShort) "Short (≤ 5 min)" else "Video (> 5 min)")
                }
            },
            confirmButton = {
                TextButton(onClick = { infoVideo = null }) {
                    Text("Close", color = palette.secondary)
                }
            }
        )
    }

    // Add single video to Video Playlist
    addToPlaylistVideo?.let { vid ->
        AlertDialog(
            onDismissRequest = { addToPlaylistVideo = null },
            containerColor = palette.sheetSurface,
            title = { Text("Add to Video Playlist", color = palette.inkPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = palette.secondaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                createPlaylistSeedIds = listOf(vid.id)
                                addToPlaylistVideo = null
                                createPlaylistOpen = true
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(painterResource(R.drawable.ic_ui_add), null, tint = palette.secondary)
                            Spacer(Modifier.width(8.dp))
                            Text("Create New Playlist", style = MaterialTheme.typography.titleSmall, color = palette.secondary)
                        }
                    }
                    videoPlaylists.forEach { pl ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = palette.surfaceHigh.copy(alpha = 0.5f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onAddVideosToPlaylist(pl.id, listOf(vid.id))
                                    addToPlaylistVideo = null
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(painterResource(R.drawable.ic_ui_playlist_play), null, tint = palette.inkSecondary)
                                Spacer(Modifier.width(8.dp))
                                Text(pl.name, style = MaterialTheme.typography.titleSmall, color = palette.inkPrimary, modifier = Modifier.weight(1f))
                                Text("${pl.videoCount}", style = MaterialTheme.typography.labelSmall, color = palette.inkMuted)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { addToPlaylistVideo = null }) {
                    Text("Cancel", color = palette.inkSecondary)
                }
            }
        )
    }

    // Create Video Playlist Dialog
    if (createPlaylistOpen) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { createPlaylistOpen = false },
            containerColor = palette.sheetSurface,
            title = { Text("New Video Playlist", color = palette.inkPrimary) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text("e.g. Movie Night", color = palette.inkMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (name.isNotBlank()) {
                        onCreateVideoPlaylist(name.trim(), createPlaylistSeedIds)
                        createPlaylistSeedIds = emptyList()
                        createPlaylistOpen = false
                    }
                }) {
                    Text("Create", color = palette.secondary)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    createPlaylistSeedIds = emptyList()
                    createPlaylistOpen = false
                }) { Text("Cancel", color = palette.inkSecondary) }
            }
        )
    }

    // Rename Video Playlist Dialog
    renamePlaylistTarget?.let { target ->
        var name by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renamePlaylistTarget = null },
            containerColor = palette.sheetSurface,
            title = { Text("Rename Video Playlist", color = palette.inkPrimary) },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    if (name.isNotBlank()) {
                        onRenameVideoPlaylist(target.id, name.trim())
                        renamePlaylistTarget = null
                    }
                }) { Text("Save", color = palette.secondary) }
            },
            dismissButton = {
                TextButton(onClick = { renamePlaylistTarget = null }) { Text("Cancel", color = palette.inkSecondary) }
            }
        )
    }

    // Enlarged Searchable Video Picker for Playlist
    pickerForPlaylist?.let { pl ->
        val existingSet = remember(pl.videoIds) { pl.videoIds.toSet() }
        val pickerItems = remember(videos, existingSet) {
            videos.map { vid ->
                SelectableMediaRow(
                    key = vid.id,
                    title = vid.title,
                    subtitle = "${vid.folderName.ifBlank { "Videos" }} • ${vid.qualityBadge}",
                    artworkUri = vid.thumbnailUri,
                    trailingBadge = formatDuration(vid.durationMs),
                    alreadyAdded = vid.id in existingSet
                )
            }
        }
        SearchableMultiPickerSheet(
            title = "Add to ${pl.name}",
            subtitle = "${videos.count { it.id !in existingSet }} videos available",
            items = pickerItems,
            confirmLabel = { count -> if (count == 0) "Add Videos" else "Add $count ${if (count == 1) "Video" else "Videos"}" },
            searchPlaceholder = "Search videos by name or folder...",
            onDismiss = { pickerForPlaylist = null },
            onConfirm = { ids ->
                if (ids.isNotEmpty()) onAddVideosToPlaylist(pl.id, ids)
                pickerForPlaylist = null
            }
        )
    }

    // Delete Video File Confirmation Dialog
    deleteConfirmVideo?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteConfirmVideo = null },
            containerColor = palette.sheetSurface,
            title = {
                Text("Delete Video?", color = palette.inkPrimary)
            },
            text = {
                Text(
                    text = "Permanently delete \"${target.title}\" from your device? This cannot be undone.",
                    color = palette.inkSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteVideoFile(target)
                        deleteConfirmVideo = null
                    },
                    modifier = Modifier.testTag("confirm_delete_video_button")
                ) {
                    Text("Delete", color = palette.error, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmVideo = null }) {
                    Text("Cancel", color = palette.inkSecondary)
                }
            }
        )
    }
}

@Composable
private fun VideosFolderOrGridPage(
    videos: List<VideoItem>,
    favoriteVideoIds: Set<String>,
    openedFolderName: String?,
    sortMode: VideoSortOrder,
    onChangeSortMode: (VideoSortOrder) -> Unit,
    bottomContentPadding: Dp,
    initialScrollIndex: Int = 0,
    initialScrollOffset: Int = 0,
    onSaveScroll: (Int, Int) -> Unit = { _, _ -> },
    onOpenFolder: (String) -> Unit,
    onCloseFolder: () -> Unit,
    onLoadThumbnailUri: suspend (String) -> String?,
    onPlayVideo: (VideoItem, Boolean) -> Unit,
    onAddToPlaylist: (VideoItem) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onPickSubtitles: (VideoItem) -> Unit,
    onShareVideo: (VideoItem) -> Unit,
    onShowInfo: (VideoItem) -> Unit,
    onDeleteVideo: (VideoItem) -> Unit
) {
    val palette = LocalTempoPalette.current

    if (openedFolderName != null) {
        val folderVideos = remember(videos, openedFolderName) {
            videos.filter { it.folderName.ifBlank { "Videos" } == openedFolderName }
        }
        BackHandler(onBack = onCloseFolder)
        if (folderVideos.isEmpty()) {
            LaunchedEffect(Unit) { onCloseFolder() }
        }
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onCloseFolder, modifier = Modifier.testTag("video_folder_back_button")) {
                    Icon(painterResource(R.drawable.ic_ui_arrow_back), "Back to folders", tint = palette.inkPrimary)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = openedFolderName,
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${folderVideos.size} ${if (folderVideos.size == 1) "video" else "videos"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.inkMuted
                    )
                }
                if (folderVideos.isNotEmpty()) {
                    TextButton(onClick = { onPlayVideo(folderVideos.first(), true) }) {
                        Icon(painterResource(R.drawable.ic_ui_play_arrow), null, tint = palette.secondary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Play", color = palette.secondary)
                    }
                }
            }
            VideoTwoColumnGrid(
                videos = folderVideos,
                favoriteVideoIds = favoriteVideoIds,
                bottomContentPadding = bottomContentPadding,
                onLoadThumbnailUri = onLoadThumbnailUri,
                onPlayVideo = onPlayVideo,
                onAddToPlaylist = onAddToPlaylist,
                onToggleFavorite = onToggleFavorite,
                onPickSubtitles = onPickSubtitles,
                onShareVideo = onShareVideo,
                onShowInfo = onShowInfo,
                onDeleteVideo = onDeleteVideo
            )
        }
    } else if (videos.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxSize().padding(bottom = bottomContentPadding),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "No videos longer than 5 minutes found.\nCheck Shorts for clips ≤ 5 min.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.inkMuted,
                textAlign = TextAlign.Center
            )
        }
    } else {
        // Group by folder: folders with >1 video show 2x2 Mosaic Folder Card (VLC style); singletons show inline
        val folderGroups = remember(videos) {
            videos.groupBy { it.folderName.ifBlank { "Videos" } }
        }
        val entries = remember(folderGroups) {
            buildList {
                folderGroups.forEach { (folder, list) ->
                    if (list.size > 1) {
                        add(VlcGridEntry.Folder(folder, list))
                    } else {
                        list.forEach { add(VlcGridEntry.SingleVideo(it)) }
                    }
                }
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            VideoSortControlRow(
                countLabel = "${videos.size} ${if (videos.size == 1) "video" else "videos"}",
                sortMode = sortMode,
                onChangeSortMode = onChangeSortMode
            )
            BoxWithConstraints(modifier = Modifier.weight(1f)) {
                val columns = if (maxWidth < 600.dp) GridCells.Fixed(2) else GridCells.Adaptive(minSize = 190.dp)
                val gridState = rememberLazyGridState(
                    initialFirstVisibleItemIndex = initialScrollIndex,
                    initialFirstVisibleItemScrollOffset = initialScrollOffset
                )
                @OptIn(FlowPreview::class)
                LaunchedEffect(gridState) {
                    snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
                        .distinctUntilChanged()
                        .debounce(300L)
                        .collect { (idx, off) -> onSaveScroll(idx, off) }
                }
                LazyVerticalGrid(
                    state = gridState,
                    columns = columns,
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = bottomContentPadding),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(entries, key = { it.key }) { entry ->
                        when (entry) {
                            is VlcGridEntry.Folder -> VlcFolderGridCard(
                                title = entry.name,
                                videos = entry.videos,
                                onLoadThumbnailUri = onLoadThumbnailUri,
                                onClick = { onOpenFolder(entry.name) },
                                onPlayFirst = {
                                    entry.videos.firstOrNull()?.let { onPlayVideo(it, true) }
                                }
                            )
                            is VlcGridEntry.SingleVideo -> VlcVideoGridCard(
                                video = entry.video,
                                isFavorite = entry.video.id in favoriteVideoIds,
                                onLoadThumbnailUri = onLoadThumbnailUri,
                                onPlay = { onPlayVideo(entry.video, true) },
                                onPlayFromStart = { onPlayVideo(entry.video, false) },
                                onAddToPlaylist = { onAddToPlaylist(entry.video) },
                                onToggleFavorite = { onToggleFavorite(entry.video.id) },
                                onPickSubtitles = { onPickSubtitles(entry.video) },
                                onShare = { onShareVideo(entry.video) },
                                onShowInfo = { onShowInfo(entry.video) },
                                onDelete = { onDeleteVideo(entry.video) }
                            )
                        }
                    }
                }
            }
        }
    }
}

private sealed interface VlcGridEntry {
    val key: String
    data class Folder(val name: String, val videos: List<VideoItem>) : VlcGridEntry {
        override val key: String = "folder_$name"
    }
    data class SingleVideo(val video: VideoItem) : VlcGridEntry {
        override val key: String = "vid_${video.id}"
    }
}

@Composable
private fun ShortsGridPage(
    shorts: List<VideoItem>,
    favoriteVideoIds: Set<String>,
    sortMode: VideoSortOrder,
    onChangeSortMode: (VideoSortOrder) -> Unit,
    bottomContentPadding: Dp,
    onLoadThumbnailUri: suspend (String) -> String?,
    onPlayVideo: (VideoItem, Boolean) -> Unit,
    onAddToPlaylist: (VideoItem) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onPickSubtitles: (VideoItem) -> Unit,
    onShareVideo: (VideoItem) -> Unit,
    onShowInfo: (VideoItem) -> Unit,
    onDeleteVideo: (VideoItem) -> Unit,
    onPickFolder: () -> Unit
) {
    val palette = LocalTempoPalette.current
    if (shorts.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 28.dp, end = 28.dp, bottom = bottomContentPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            TempoBreathingEmptyEmblem(iconRes = R.drawable.ic_ui_videocam, accentColor = palette.secondary)
            Spacer(Modifier.height(16.dp))
            Text("No Shorts yet", style = MaterialTheme.typography.headlineSmall, color = palette.inkPrimary)
            Spacer(Modifier.height(6.dp))
            Text(
                "Videos 5 minutes or shorter automatically appear here.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.inkSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = onPickFolder, shape = RoundedCornerShape(14.dp)) {
                Icon(painterResource(R.drawable.ic_ui_create_new_folder), null, tint = palette.secondary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add Video Folder", color = palette.inkPrimary)
            }
        }
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            VideoSortControlRow(
                countLabel = "${shorts.size} ${if (shorts.size == 1) "short" else "shorts"}",
                sortMode = sortMode,
                onChangeSortMode = onChangeSortMode
            )
            VideoTwoColumnGrid(
                videos = shorts,
                favoriteVideoIds = favoriteVideoIds,
                bottomContentPadding = bottomContentPadding,
                onLoadThumbnailUri = onLoadThumbnailUri,
                onPlayVideo = onPlayVideo,
                onAddToPlaylist = onAddToPlaylist,
                onToggleFavorite = onToggleFavorite,
                onPickSubtitles = onPickSubtitles,
                onShareVideo = onShareVideo,
                onShowInfo = onShowInfo,
                onDeleteVideo = onDeleteVideo
            )
        }
    }
}

@Composable
private fun VideoPlaylistsPage(
    playlists: List<VideoPlaylistSummary>,
    videosById: Map<String, VideoItem>,
    favoriteVideoIds: Set<String>,
    openedPlaylistId: Long?,
    bottomContentPadding: Dp,
    onOpenPlaylist: (Long) -> Unit,
    onClosePlaylist: () -> Unit,
    onCreatePlaylist: () -> Unit,
    onRenamePlaylist: (VideoPlaylistSummary) -> Unit,
    onDeletePlaylist: (VideoPlaylistSummary) -> Unit,
    onRequestAddVideos: (VideoPlaylistSummary) -> Unit,
    onRemoveVideoFromPlaylist: (Long, String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onPickSubtitles: (VideoItem) -> Unit,
    onShareVideo: (VideoItem) -> Unit,
    onLoadThumbnailUri: suspend (String) -> String?,
    onPlayVideo: (VideoItem, Boolean) -> Unit,
    onShowInfo: (VideoItem) -> Unit
) {
    val palette = LocalTempoPalette.current
    val opened = playlists.firstOrNull { it.id == openedPlaylistId }

    if (opened != null) {
        val plVideos = remember(opened.videoIds, videosById) {
            opened.videoIds.mapNotNull { videosById[it] }
        }
        BackHandler(onBack = onClosePlaylist)
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClosePlaylist) {
                    Icon(painterResource(R.drawable.ic_ui_arrow_back), "Back to video playlists", tint = palette.inkPrimary)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(opened.name, style = MaterialTheme.typography.titleLarge, color = palette.inkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${plVideos.size} ${if (plVideos.size == 1) "video" else "videos"}", style = MaterialTheme.typography.bodySmall, color = palette.inkMuted)
                }
                IconButton(onClick = { onRequestAddVideos(opened) }, modifier = Modifier.testTag("video_playlist_add_videos_button")) {
                    Icon(painterResource(R.drawable.ic_ui_library_add), "Add videos", tint = palette.secondary)
                }
                if (plVideos.isNotEmpty()) {
                    IconButton(onClick = { onPlayVideo(plVideos.first(), true) }) {
                        Icon(painterResource(R.drawable.ic_ui_play_arrow), "Play playlist", tint = palette.secondary)
                    }
                }
            }
            if (plVideos.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(bottom = bottomContentPadding),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text("Playlist is empty", style = MaterialTheme.typography.titleMedium, color = palette.inkPrimary)
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { onRequestAddVideos(opened) },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.secondary, contentColor = palette.onSecondary)
                    ) {
                        Icon(painterResource(R.drawable.ic_ui_library_add), null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add Videos")
                    }
                }
            } else {
                VideoTwoColumnGrid(
                    videos = plVideos,
                    favoriteVideoIds = favoriteVideoIds,
                    bottomContentPadding = bottomContentPadding,
                    onLoadThumbnailUri = onLoadThumbnailUri,
                    onPlayVideo = onPlayVideo,
                    onAddToPlaylist = { _ -> onRequestAddVideos(opened) },
                    onToggleFavorite = onToggleFavorite,
                    onPickSubtitles = onPickSubtitles,
                    onShareVideo = onShareVideo,
                    onShowInfo = onShowInfo,
                    onDeleteVideo = { vid -> onRemoveVideoFromPlaylist(opened.id, vid.id) },
                    removeLabel = "Remove from Playlist"
                )
            }
        }
    } else if (playlists.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 28.dp, end = 28.dp, bottom = bottomContentPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            TempoBreathingEmptyEmblem(iconRes = R.drawable.ic_ui_playlist_play, accentColor = palette.secondary)
            Spacer(Modifier.height(16.dp))
            Text("No video playlists yet", style = MaterialTheme.typography.headlineSmall, color = palette.inkPrimary)
            Spacer(Modifier.height(6.dp))
            Text(
                "Group series episodes, clips, or favorite movies into custom playlists.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.inkSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = onCreatePlaylist,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = palette.secondary, contentColor = palette.onSecondary),
                modifier = Modifier.height(48.dp).testTag("create_video_playlist_button")
            ) {
                Icon(painterResource(R.drawable.ic_ui_add), null)
                Spacer(Modifier.width(6.dp))
                Text("New Video Playlist")
            }
        }
    } else {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val columns = if (maxWidth < 600.dp) GridCells.Fixed(2) else GridCells.Adaptive(minSize = 190.dp)
            LazyVerticalGrid(
                columns = columns,
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = bottomContentPadding),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "create_vid_pl_btn") {
                    OutlinedButton(
                        onClick = onCreatePlaylist,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, palette.secondary.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("create_video_playlist_button")
                    ) {
                        Icon(painterResource(R.drawable.ic_ui_add), null, tint = palette.secondary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("New Video Playlist", color = palette.secondary)
                    }
                }
                items(playlists, key = { "vpl_${it.id}" }) { pl ->
                    val plVideos = pl.videoIds.mapNotNull { videosById[it] }
                    var menuOpen by remember { mutableStateOf(false) }
                    VlcMosaicGridCard(
                        title = pl.name,
                        subtitle = "${pl.videoCount} ${if (pl.videoCount == 1) "video" else "videos"}",
                        videos = plVideos,
                        onLoadThumbnailUri = onLoadThumbnailUri,
                        onClick = { onOpenPlaylist(pl.id) },
                        menuOpen = menuOpen,
                        onToggleMenu = { menuOpen = it },
                        menuContent = {
                            DropdownMenuItem(
                                text = { Text("Play", color = palette.inkPrimary) },
                                onClick = {
                                    menuOpen = false
                                    plVideos.firstOrNull()?.let { onPlayVideo(it, true) }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Add Videos", color = palette.inkPrimary) },
                                leadingIcon = { Icon(painterResource(R.drawable.ic_ui_library_add), null, tint = palette.secondary) },
                                onClick = {
                                    menuOpen = false
                                    onRequestAddVideos(pl)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Rename", color = palette.inkPrimary) },
                                leadingIcon = { Icon(painterResource(R.drawable.ic_ui_edit), null, tint = palette.inkSecondary) },
                                onClick = {
                                    menuOpen = false
                                    onRenamePlaylist(pl)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete", color = palette.error) },
                                leadingIcon = { Icon(painterResource(R.drawable.ic_ui_delete_outline), null, tint = palette.error) },
                                onClick = {
                                    menuOpen = false
                                    onDeletePlaylist(pl)
                                }
                            )
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun VideoTwoColumnGrid(
    videos: List<VideoItem>,
    favoriteVideoIds: Set<String> = emptySet(),
    bottomContentPadding: Dp,
    onLoadThumbnailUri: suspend (String) -> String?,
    onPlayVideo: (VideoItem, Boolean) -> Unit,
    onAddToPlaylist: (VideoItem) -> Unit,
    onToggleFavorite: (String) -> Unit = {},
    onPickSubtitles: (VideoItem) -> Unit = {},
    onShareVideo: (VideoItem) -> Unit = {},
    onShowInfo: (VideoItem) -> Unit,
    onDeleteVideo: (VideoItem) -> Unit,
    removeLabel: String = "Delete"
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val columns = if (maxWidth < 600.dp) GridCells.Fixed(2) else GridCells.Adaptive(minSize = 190.dp)
        LazyVerticalGrid(
            columns = columns,
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = bottomContentPadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(videos, key = { it.id }) { video ->
                VlcVideoGridCard(
                    video = video,
                    isFavorite = video.id in favoriteVideoIds,
                    onLoadThumbnailUri = onLoadThumbnailUri,
                    onPlay = { onPlayVideo(video, true) },
                    onPlayFromStart = { onPlayVideo(video, false) },
                    onAddToPlaylist = { onAddToPlaylist(video) },
                    onToggleFavorite = { onToggleFavorite(video.id) },
                    onPickSubtitles = { onPickSubtitles(video) },
                    onShare = { onShareVideo(video) },
                    onShowInfo = { onShowInfo(video) },
                    onDelete = { onDeleteVideo(video) },
                    removeLabel = removeLabel
                )
            }
        }
    }
}

@Composable
private fun VlcVideoGridCard(
    video: VideoItem,
    isFavorite: Boolean = false,
    onLoadThumbnailUri: suspend (String) -> String?,
    onPlay: () -> Unit,
    onPlayFromStart: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onToggleFavorite: () -> Unit = {},
    onPickSubtitles: () -> Unit = {},
    onShare: () -> Unit = {},
    onShowInfo: () -> Unit,
    onDelete: () -> Unit,
    removeLabel: String = "Delete"
) {
    val context = LocalContext.current
    val palette = LocalTempoPalette.current
    var menuOpen by remember { mutableStateOf(false) }
    val thumbUri by produceState(initialValue = video.thumbnailUri, key1 = video.uri) {
        if (value.isNullOrBlank()) {
            value = onLoadThumbnailUri(video.uri)
        }
    }
    // Sample top-right quadrant luminance off-main-thread so the 3-dot icon is crisp on light and dark thumbnails
    val topRightIsLight by produceState(initialValue = false, key1 = thumbUri) {
        val raw = thumbUri ?: return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                val bmp = when {
                    raw.startsWith("content://") -> context.contentResolver.openInputStream(Uri.parse(raw))?.use {
                        BitmapFactory.decodeStream(it, null, opts)
                    }
                    raw.startsWith("file://") -> Uri.parse(raw).path?.let { BitmapFactory.decodeFile(it, opts) }
                    raw.startsWith("/") -> File(raw).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath, opts) }
                    else -> null
                } ?: return@runCatching false
                try {
                    val xStart = (bmp.width * 0.65f).toInt().coerceIn(0, (bmp.width - 1).coerceAtLeast(0))
                    val yEnd = (bmp.height * 0.35f).toInt().coerceIn(1, bmp.height.coerceAtLeast(1))
                    var lumSum = 0.0
                    var count = 0
                    val stepX = ((bmp.width - xStart) / 6).coerceAtLeast(1)
                    val stepY = (yEnd / 6).coerceAtLeast(1)
                    var y = 0
                    while (y < yEnd) {
                        var x = xStart
                        while (x < bmp.width) {
                            val px = bmp.getPixel(x, y)
                            val r = (px ushr 16) and 0xFF
                            val g = (px ushr 8) and 0xFF
                            val b = px and 0xFF
                            lumSum += (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
                            count++
                            x += stepX
                        }
                        y += stepY
                    }
                    count > 0 && (lumSum / count) > 0.62
                } finally {
                    if (!bmp.isRecycled) bmp.recycle()
                }
            }.getOrDefault(false)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .tempoPressScale(targetScale = 0.97f)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onPlay)
            .testTag("video_card_${video.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF141720), Color(0xFF0A0B0E))))
        ) {
            if (!thumbUri.isNullOrBlank()) {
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

            // Top-left resolution + watched checkmark pills (exact VLC look)
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = Color.Black.copy(alpha = 0.68f)
                ) {
                    Text(
                        text = video.qualityBadge,
                        style = MonoBadgeStyle.copy(fontSize = 10.sp),
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
                if (video.isWatched) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = Color.Black.copy(alpha = 0.68f)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_ui_check),
                            contentDescription = "Watched",
                            tint = Color.White,
                            modifier = Modifier
                                .padding(2.dp)
                                .size(12.dp)
                        )
                    }
                }
            }

            // Top-right 3-dot overflow menu with Glass-theme frosting or adaptive luminance pill
            Box(modifier = Modifier.align(Alignment.TopEnd)) {
                val menuIconTint = when {
                    palette.isLiquidGlass && topRightIsLight -> Color.Black
                    palette.isLiquidGlass -> Color.White
                    topRightIsLight -> Color.Black
                    else -> Color.White
                }
                val menuPillBg = when {
                    palette.isLiquidGlass && topRightIsLight -> Color.White.copy(alpha = 0.52f)
                    palette.isLiquidGlass -> Color.White.copy(alpha = 0.22f)
                    topRightIsLight -> Color.White.copy(alpha = 0.42f)
                    else -> Color.Black.copy(alpha = 0.36f)
                }
                val menuPillBorderColor = if (palette.isLiquidGlass) {
                    Color.White.copy(alpha = if (topRightIsLight) 0.70f else 0.42f)
                } else {
                    Color.Transparent
                }
                IconButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier.testTag("video_menu_${video.id}")
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(menuPillBg)
                            .then(
                                if (palette.isLiquidGlass) {
                                    Modifier.border(1.dp, menuPillBorderColor, CircleShape)
                                } else Modifier
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_ui_more_vert),
                            contentDescription = "Video options",
                            tint = menuIconTint,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    shape = RoundedCornerShape(18.dp),
                    containerColor = videoMenuContainerColor(palette),
                    border = videoMenuBorder(palette)
                ) {
                    DropdownMenuItem(
                        text = { Text("Play", color = palette.inkPrimary) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_ui_play_arrow), null, tint = palette.secondary) },
                        onClick = { menuOpen = false; onPlay() }
                    )
                    if (video.resumeProgress > 0.02f) {
                        DropdownMenuItem(
                            text = { Text("Play from Start", color = palette.inkPrimary) },
                            onClick = { menuOpen = false; onPlayFromStart() }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Add to Playlist", color = palette.inkPrimary) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_ui_playlist_add), null, tint = palette.primary) },
                        onClick = { menuOpen = false; onAddToPlaylist() }
                    )
                    DropdownMenuItem(
                        text = { Text(if (isFavorite) "Remove from Favourites" else "Add to Favourites", color = palette.inkPrimary) },
                        leadingIcon = {
                            Icon(
                                painter = painterResource(if (isFavorite) R.drawable.ic_ui_favorite else R.drawable.ic_ui_favorite_border),
                                contentDescription = null,
                                tint = if (isFavorite) palette.primary else palette.inkSecondary
                            )
                        },
                        onClick = { menuOpen = false; onToggleFavorite() }
                    )
                    DropdownMenuItem(
                        text = { Text("Download Subtitles", color = palette.inkPrimary) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_ui_subtitles), null, tint = palette.inkSecondary) },
                        onClick = { menuOpen = false; onPickSubtitles() }
                    )
                    DropdownMenuItem(
                        text = { Text("Share", color = palette.inkPrimary) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_ui_share), null, tint = palette.inkSecondary) },
                        onClick = { menuOpen = false; onShare() }
                    )
                    DropdownMenuItem(
                        text = { Text("Folder & Info", color = palette.inkPrimary) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_ui_info), null, tint = palette.inkSecondary) },
                        onClick = { menuOpen = false; onShowInfo() }
                    )
                    DropdownMenuItem(
                        text = { Text(removeLabel, color = palette.error) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_ui_delete_outline), null, tint = palette.error) },
                        onClick = { menuOpen = false; onDelete() }
                    )
                }
            }

            // Thin orange/accent bottom progress line for watched/resumable videos
            if (video.resumeProgress > 0.02f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .align(Alignment.BottomStart)
                        .background(Color.White.copy(alpha = 0.25f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(video.resumeProgress)
                            .height(3.dp)
                            .background(palette.secondary)
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Text(
            text = video.title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = palette.inkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
        Text(
            text = if (video.durationMs > 0L) formatDuration(video.durationMs) else video.folderName.ifBlank { "Video" },
            style = MaterialTheme.typography.bodySmall,
            color = palette.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
    }
}

@Composable
private fun VlcFolderGridCard(
    title: String,
    videos: List<VideoItem>,
    onLoadThumbnailUri: suspend (String) -> String?,
    onClick: () -> Unit,
    onPlayFirst: () -> Unit
) {
    val palette = LocalTempoPalette.current
    var menuOpen by remember { mutableStateOf(false) }
    VlcMosaicGridCard(
        title = title,
        subtitle = "${videos.size} videos",
        videos = videos,
        onLoadThumbnailUri = onLoadThumbnailUri,
        onClick = onClick,
        menuOpen = menuOpen,
        onToggleMenu = { menuOpen = it },
        menuContent = {
            DropdownMenuItem(
                text = { Text("Open Folder", color = palette.inkPrimary) },
                onClick = { menuOpen = false; onClick() }
            )
            DropdownMenuItem(
                text = { Text("Play First Video", color = palette.inkPrimary) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_ui_play_arrow), null, tint = palette.secondary) },
                onClick = { menuOpen = false; onPlayFirst() }
            )
        }
    )
}

@Composable
private fun VlcMosaicGridCard(
    title: String,
    subtitle: String,
    videos: List<VideoItem>,
    onLoadThumbnailUri: suspend (String) -> String?,
    onClick: () -> Unit,
    menuOpen: Boolean,
    onToggleMenu: (Boolean) -> Unit,
    menuContent: @Composable () -> Unit
) {
    val palette = LocalTempoPalette.current
    val mosaicList = remember(videos) { videos.take(4) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .tempoPressScale(targetScale = 0.97f)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF141720))
        ) {
            if (mosaicList.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_ui_playlist_play), null, tint = palette.secondary, modifier = Modifier.size(34.dp))
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        MosaicCell(video = mosaicList.getOrNull(0), onLoadThumbnailUri = onLoadThumbnailUri, modifier = Modifier.weight(1f).fillMaxHeight())
                        MosaicCell(video = mosaicList.getOrNull(1), onLoadThumbnailUri = onLoadThumbnailUri, modifier = Modifier.weight(1f).fillMaxHeight())
                    }
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        MosaicCell(video = mosaicList.getOrNull(2), onLoadThumbnailUri = onLoadThumbnailUri, modifier = Modifier.weight(1f).fillMaxHeight())
                        MosaicCell(video = mosaicList.getOrNull(3), onLoadThumbnailUri = onLoadThumbnailUri, modifier = Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }

            Box(modifier = Modifier.align(Alignment.TopEnd)) {
                IconButton(onClick = { onToggleMenu(true) }) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(
                                if (palette.isLiquidGlass) Color.White.copy(alpha = 0.22f)
                                else Color.Black.copy(alpha = 0.36f)
                            )
                            .then(
                                if (palette.isLiquidGlass) {
                                    Modifier.border(1.dp, Color.White.copy(alpha = 0.40f), CircleShape)
                                } else Modifier
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(painterResource(R.drawable.ic_ui_more_vert), "Options", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { onToggleMenu(false) },
                    shape = RoundedCornerShape(18.dp),
                    containerColor = videoMenuContainerColor(palette),
                    border = videoMenuBorder(palette)
                ) {
                    menuContent()
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = palette.inkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = palette.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
    }
}

@Composable
private fun MosaicCell(
    video: VideoItem?,
    onLoadThumbnailUri: suspend (String) -> String?,
    modifier: Modifier = Modifier
) {
    if (video == null) {
        Box(modifier = modifier.background(Color(0xFF1A1D28)))
        return
    }
    val thumb by produceState(initialValue = video.thumbnailUri, key1 = video.uri) {
        if (value.isNullOrBlank()) value = onLoadThumbnailUri(video.uri)
    }
    if (!thumb.isNullOrBlank()) {
        AsyncImage(
            model = thumb,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        Image(
            painter = painterResource(R.drawable.img_empty_video_1798021021738),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    }
}

@Composable
private fun VideoSortControlRow(
    countLabel: String,
    sortMode: VideoSortOrder,
    onChangeSortMode: (VideoSortOrder) -> Unit
) {
    val palette = LocalTempoPalette.current
    var menuOpen by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = countLabel,
            style = MaterialTheme.typography.labelMedium,
            color = palette.inkMuted
        )

        Box {
            Surface(
                onClick = { menuOpen = true },
                shape = RoundedCornerShape(999.dp),
                color = palette.surface,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("video_sort_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_ui_sort),
                        contentDescription = "Sort videos",
                        tint = palette.secondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = sortMode.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.inkPrimary,
                        maxLines = 1
                    )
                }
            }

            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                shape = RoundedCornerShape(18.dp),
                containerColor = videoMenuContainerColor(palette),
                border = videoMenuBorder(palette)
            ) {
                VideoSortOrder.entries.forEach { mode ->
                    val selected = mode == sortMode
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = mode.label,
                                color = if (selected) palette.secondary else palette.inkPrimary,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                            )
                        },
                        trailingIcon = {
                            if (selected) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_ui_check),
                                    contentDescription = "Selected",
                                    tint = palette.secondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        },
                        onClick = {
                            menuOpen = false
                            onChangeSortMode(mode)
                        },
                        modifier = Modifier.testTag("video_sort_${mode.name.lowercase()}")
                    )
                }
            }
        }
    }
}

@Composable
private fun VideosEmptyState(
    bottomContentPadding: Dp,
    onScanVideos: () -> Unit,
    onPickFolder: () -> Unit,
    onPickVideosPhotoPicker: () -> Unit,
    onPickVideosFiles: () -> Unit
) {
    val palette = LocalTempoPalette.current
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
            text = "Pick a video folder or scan your phone. Videos play smoothly with VLC gestures, PiP, and mini-player preview.",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.inkSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(22.dp))
        Button(
            onClick = onPickFolder,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = palette.secondary,
                contentColor = palette.onSecondary
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .tempoPressScale()
                .testTag("pick_video_folder_empty_button")
        ) {
            Icon(painterResource(R.drawable.ic_ui_create_new_folder), null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Select Video Folder", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onScanVideos,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, palette.border),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.inkPrimary),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .tempoPressScale()
                    .testTag("scan_videos_empty_button")
            ) {
                Icon(painterResource(R.drawable.ic_ui_refresh), null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Scan Device", style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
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
                Icon(painterResource(R.drawable.ic_ui_video_library), null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Gallery", style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
        Spacer(Modifier.height(6.dp))
        TextButton(onClick = onPickVideosFiles) {
            Text("Or browse video files directly", color = palette.inkSecondary)
        }
    }
}

@Composable
private fun VideoDetailRow(label: String, value: String) {
    val palette = LocalTempoPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = palette.inkMuted)
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = palette.inkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun videoMenuContainerColor(palette: com.example.ui.theme.TempoPalette): Color =
    if (palette.isLiquidGlass) Color(0xFF141418).copy(alpha = 0.90f) else palette.sheetSurface

private fun videoMenuBorder(palette: com.example.ui.theme.TempoPalette): BorderStroke? =
    if (palette.isLiquidGlass) BorderStroke(1.dp, palette.cardBorderBrush()) else null
