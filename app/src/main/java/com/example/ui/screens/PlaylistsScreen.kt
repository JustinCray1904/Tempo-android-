package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.PlaylistSummary
import com.example.data.model.Track
import com.example.data.model.formatDuration
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import com.example.ui.components.CollectionDetailPage
import com.example.ui.components.SearchableMultiPickerSheet
import com.example.ui.components.SelectableMediaRow
import com.example.ui.components.TempoArtwork
import com.example.ui.components.TempoBreathingEmptyEmblem
import com.example.ui.motion.tempoPressScale
import com.example.ui.theme.LocalTempoPalette
import com.example.ui.theme.MonoTimeStyle

private sealed interface OpenPlaylistTarget {
    data class Custom(val id: Long) : OpenPlaylistTarget
    data object Favorites : OpenPlaylistTarget
}

@Composable
fun PlaylistsScreen(
    playlists: List<PlaylistSummary>,
    allTracks: List<Track>,
    currentTrackUri: String? = null,
    isPlaying: Boolean = false,
    artworkRevisions: Map<String, Int> = emptyMap(),
    hashForTrack: (Track) -> String = { it.id },
    bottomContentPadding: Dp,
    onCreatePlaylist: (String) -> Unit,
    onRenamePlaylist: (Long, String) -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onRemoveTrackFromPlaylist: (Long, String) -> Unit,
    onMoveTrackInPlaylist: (Long, Int, Int) -> Unit = { _, _, _ -> },
    onAddTracksToPlaylist: (Long, List<Track>) -> Unit = { _, _ -> },
    onSetPlaylistCover: (Long, Uri) -> Unit = { _, _ -> },
    onClearPlaylistCover: (Long) -> Unit = {},
    onToggleFavorite: (Track) -> Unit = {},
    onEnqueueNext: (Track) -> Unit = {},
    onPlayTracks: (List<Track>, Int) -> Unit,
    onTrueShuffle: (List<Track>) -> Unit = { onPlayTracks(it.shuffled(), 0) }
) {
    val palette = LocalTempoPalette.current
    var createDialogOpen by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<PlaylistSummary?>(null) }
    var openTarget by remember { mutableStateOf<OpenPlaylistTarget?>(null) }

    val favoriteTracks = remember(allTracks) { allTracks.filter { it.isFavorite } }
    val trackByUri = remember(allTracks) { allTracks.associateBy { it.uri } }

    AnimatedContent(
        targetState = openTarget,
        transitionSpec = {
            if (targetState != null) {
                (slideInHorizontally { it / 5 } + fadeIn()) togetherWith
                    (slideOutHorizontally { -it / 6 } + fadeOut())
            } else {
                (slideInHorizontally { -it / 5 } + fadeIn()) togetherWith
                    (slideOutHorizontally { it / 6 } + fadeOut())
            }
        },
        label = "playlist_page_transition",
        modifier = Modifier.fillMaxSize()
    ) { target ->
        if (target == null) {
            // Playlists Directory
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Transparent)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Playlists", style = MaterialTheme.typography.displaySmall, color = palette.inkPrimary)
                        Text(
                            text = "${playlists.size} custom • ${favoriteTracks.size} favorites",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.inkMuted
                        )
                    }
                    IconButton(
                        onClick = { createDialogOpen = true },
                        modifier = Modifier.testTag("create_playlist_button")
                    ) {
                        Icon(painterResource(R.drawable.ic_ui_add), "Create playlist", tint = palette.primary, modifier = Modifier.size(26.dp))
                    }
                }

                BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    val gridColumns = if (maxWidth < 600.dp) GridCells.Fixed(1) else GridCells.Adaptive(minSize = 280.dp)
                    LazyVerticalGrid(
                        columns = gridColumns,
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 4.dp,
                            bottom = bottomContentPadding
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Favorites spotlight card
                        item(key = "favorites_card", span = { GridItemSpan(maxLineSpan) }) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = palette.primaryContainer,
                            border = BorderStroke(1.dp, palette.cardBorderBrush(palette.primary)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .tempoPressScale(targetScale = 0.97f)
                                .clip(RoundedCornerShape(20.dp))
                                .clickable { openTarget = OpenPlaylistTarget.Favorites }
                                .testTag("favorites_playlist_card")
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(palette.primary),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(painterResource(R.drawable.ic_ui_favorite), null, tint = palette.onPrimary, modifier = Modifier.size(26.dp))
                                }
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Favorites", style = MaterialTheme.typography.titleLarge, color = palette.inkPrimary)
                                    Text(
                                        "${favoriteTracks.size} loved ${if (favoriteTracks.size == 1) "song" else "songs"}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.inkSecondary
                                    )
                                }
                                if (favoriteTracks.isNotEmpty()) {
                                    IconButton(onClick = { onPlayTracks(favoriteTracks, 0) }) {
                                        Icon(painterResource(R.drawable.ic_ui_play_arrow), "Play favorites", tint = palette.primary, modifier = Modifier.size(28.dp))
                                    }
                                }
                            }
                        }
                    }

                    if (playlists.isEmpty()) {
                        item(key = "empty_playlists", span = { GridItemSpan(maxLineSpan) }) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 48.dp, horizontal = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                TempoBreathingEmptyEmblem(iconRes = R.drawable.ic_ui_queue_music, accentColor = palette.primary)
                                Spacer(Modifier.height(16.dp))
                                Text(
                                    "Build your first playlist",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = palette.inkPrimary,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "Curate mixes with custom cover art and play them completely offline.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.inkSecondary,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(18.dp))
                                Button(
                                    onClick = { createDialogOpen = true },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = palette.primary,
                                        contentColor = palette.onPrimary
                                    ),
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Icon(painterResource(R.drawable.ic_ui_add), null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("New Playlist")
                                }
                            }
                        }
                    } else {
                        gridItems(playlists, key = { it.id }) { pl ->
                            val plTracks = pl.trackUris.mapNotNull { trackByUri[it] }
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = palette.surface,
                                border = BorderStroke(1.dp, palette.cardBorderBrush()),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tempoPressScale(targetScale = 0.97f)
                                    .clip(RoundedCornerShape(18.dp))
                                    .clickable { openTarget = OpenPlaylistTarget.Custom(pl.id) }
                                    .animateItem()
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TempoArtwork(
                                        artUri = pl.coverArtUri ?: plTracks.firstOrNull()?.albumArtUri,
                                        contentDescription = pl.name,
                                        cornerRadius = 12.dp,
                                        modifier = Modifier.size(54.dp)
                                    )
                                    Spacer(Modifier.width(14.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            pl.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = palette.inkPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "${pl.trackCount} ${if (pl.trackCount == 1) "track" else "tracks"}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = palette.inkSecondary
                                        )
                                    }
                                    IconButton(onClick = { renameTarget = pl }) {
                                        Icon(painterResource(R.drawable.ic_ui_edit), "Rename playlist", tint = palette.inkSecondary, modifier = Modifier.size(19.dp))
                                    }
                                    IconButton(onClick = { onDeletePlaylist(pl.id) }) {
                                        Icon(painterResource(R.drawable.ic_ui_delete_outline), "Delete playlist", tint = palette.error.copy(alpha = 0.85f), modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        }
                    }
                }
                }
            }
        } else {
            // Dedicated Full-Screen Playlist Page
            when (target) {
                is OpenPlaylistTarget.Custom -> {
                    val freshPl = playlists.firstOrNull { it.id == target.id }
                    if (freshPl == null) {
                        openTarget = null
                    } else {
                        val plTracks = freshPl.trackUris.mapNotNull { trackByUri[it] }
                        val firstHash = plTracks.firstOrNull()?.let(hashForTrack)
                        PlaylistDetailPage(
                            title = freshPl.name,
                            subtitle = "${plTracks.size} ${if (plTracks.size == 1) "song" else "songs"}",
                            coverArtUri = freshPl.coverArtUri ?: plTracks.firstOrNull()?.albumArtUri,
                            coverTrackHash = if (freshPl.coverArtUri == null) firstHash else null,
                            coverRevision = firstHash?.let { artworkRevisions[it] ?: 0 } ?: 0,
                            hasCustomCover = freshPl.coverArtUri != null,
                            tracks = plTracks,
                            allTracks = allTracks,
                            currentTrackUri = currentTrackUri,
                            isPlaying = isPlaying,
                            isFavorites = false,
                            bottomContentPadding = bottomContentPadding,
                            onBack = { openTarget = null },
                            onPlayTracks = onPlayTracks,
                            onShufflePlay = { list ->
                                if (list.isNotEmpty()) onTrueShuffle(list)
                            },
                            onPickCover = { uri -> onSetPlaylistCover(freshPl.id, uri) },
                            onClearCover = { onClearPlaylistCover(freshPl.id) },
                            onRename = { renameTarget = freshPl },
                            onDeletePlaylist = {
                                onDeletePlaylist(freshPl.id)
                                openTarget = null
                            },
                            onAddTracks = { chosen -> onAddTracksToPlaylist(freshPl.id, chosen) },
                            onMoveTrack = { fromIdx, toIdx ->
                                onMoveTrackInPlaylist(freshPl.id, fromIdx, toIdx)
                            },
                            onToggleFavorite = onToggleFavorite,
                            onEnqueueNext = onEnqueueNext,
                            onRemoveTrack = { track -> onRemoveTrackFromPlaylist(freshPl.id, track.uri) }
                        )
                    }
                }
                OpenPlaylistTarget.Favorites -> {
                    val firstFavHash = favoriteTracks.firstOrNull()?.let(hashForTrack)
                    PlaylistDetailPage(
                        title = "Favorites",
                        subtitle = "${favoriteTracks.size} loved ${if (favoriteTracks.size == 1) "song" else "songs"}",
                        coverArtUri = favoriteTracks.firstOrNull()?.albumArtUri,
                        coverTrackHash = firstFavHash,
                        coverRevision = firstFavHash?.let { artworkRevisions[it] ?: 0 } ?: 0,
                        hasCustomCover = false,
                        tracks = favoriteTracks,
                        allTracks = allTracks,
                        currentTrackUri = currentTrackUri,
                        isPlaying = isPlaying,
                        isFavorites = true,
                        bottomContentPadding = bottomContentPadding,
                        onBack = { openTarget = null },
                        onPlayTracks = onPlayTracks,
                        onShufflePlay = { list ->
                            if (list.isNotEmpty()) onTrueShuffle(list)
                        },
                        onPickCover = null,
                        onClearCover = null,
                        onRename = null,
                        onDeletePlaylist = null,
                        onAddTracks = null,
                        onMoveTrack = null,
                        onToggleFavorite = onToggleFavorite,
                        onEnqueueNext = onEnqueueNext,
                        onRemoveTrack = { track -> onToggleFavorite(track) }
                    )
                }
            }
        }
    }

    if (createDialogOpen) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { createDialogOpen = false },
            containerColor = palette.sheetSurface,
            title = { Text("New Playlist", color = palette.inkPrimary) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text("e.g. Late Night Mix", color = palette.inkMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (name.isNotBlank()) {
                            onCreatePlaylist(name.trim())
                            createDialogOpen = false
                        }
                    }
                ) { Text("Create", color = palette.primary) }
            },
            dismissButton = {
                TextButton(onClick = { createDialogOpen = false }) { Text("Cancel", color = palette.inkSecondary) }
            }
        )
    }

    renameTarget?.let { target ->
        var name by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = palette.sheetSurface,
            title = { Text("Rename Playlist", color = palette.inkPrimary) },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true)
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (name.isNotBlank()) {
                            onRenamePlaylist(target.id, name.trim())
                            renameTarget = null
                        }
                    }
                ) { Text("Save", color = palette.primary) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel", color = palette.inkSecondary) }
            }
        )
    }
}

@Composable
private fun PlaylistDetailPage(
    title: String,
    subtitle: String,
    coverArtUri: String?,
    coverTrackHash: String? = null,
    coverRevision: Int = 0,
    hasCustomCover: Boolean,
    tracks: List<Track>,
    allTracks: List<Track>,
    currentTrackUri: String?,
    isPlaying: Boolean,
    isFavorites: Boolean,
    bottomContentPadding: Dp,
    onBack: () -> Unit,
    onPlayTracks: (List<Track>, Int) -> Unit,
    onShufflePlay: (List<Track>) -> Unit,
    onPickCover: ((Uri) -> Unit)?,
    onClearCover: (() -> Unit)?,
    onRename: (() -> Unit)?,
    onDeletePlaylist: (() -> Unit)?,
    onAddTracks: ((List<Track>) -> Unit)?,
    onMoveTrack: ((Int, Int) -> Unit)?,
    onToggleFavorite: (Track) -> Unit,
    onEnqueueNext: (Track) -> Unit,
    onRemoveTrack: (Track) -> Unit
) {
    val palette = LocalTempoPalette.current
    var showAddSongsDialog by remember { mutableStateOf(false) }
    var reorderModeActive by remember { mutableStateOf(false) }
    var moreMenuOpen by remember { mutableStateOf(false) }

    val coverPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickCover?.invoke(uri)
    }

    CollectionDetailPage(
        typeLabel = if (isFavorites) "Collection" else "Playlist",
        metaSummary = subtitle,
        title = title,
        subtitle = if (isFavorites) "Loved songs" else "Custom playlist",
        coverArtUri = coverArtUri,
        coverTrackHash = coverTrackHash,
        coverRevision = coverRevision,
        isFavoritesHero = isFavorites,
        onCoverClick = if (onPickCover != null) {
            {
                coverPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }
        } else null,
        tracks = tracks,
        currentTrackUri = currentTrackUri,
        isPlaying = isPlaying,
        bottomContentPadding = bottomContentPadding,
        backTestTag = "playlist_detail_back",
        searchTestTag = "playlist_detail_search",
        emptyTitle = if (isFavorites) "No favorites yet" else "No songs yet",
        emptyMessage = if (isFavorites) {
            "Tap the heart on any song or in the mini player to collect favorites here."
        } else {
            "Tap the add songs icon above to fill this playlist."
        },
        onBack = onBack,
        onPlayTrack = onPlayTracks,
        onShufflePlay = onShufflePlay,
        actionIcons = {
            if (onAddTracks != null) {
                IconButton(
                    onClick = { showAddSongsDialog = true },
                    modifier = Modifier.testTag("playlist_add_songs_button")
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_ui_playlist_add),
                        contentDescription = "Add songs",
                        tint = palette.inkPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            if (onPickCover != null) {
                IconButton(
                    onClick = {
                        coverPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier.testTag("playlist_change_cover_button")
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_ui_add_photo_alternate),
                        contentDescription = if (hasCustomCover) "Change cover photo" else "Add cover photo",
                        tint = palette.inkPrimary,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
            if (onMoveTrack != null && tracks.size > 1) {
                IconButton(
                    onClick = { reorderModeActive = !reorderModeActive },
                    modifier = Modifier.testTag("playlist_reorder_toggle")
                ) {
                    Icon(
                        painter = painterResource(if (reorderModeActive) R.drawable.ic_ui_check else R.drawable.ic_ui_sort),
                        contentDescription = if (reorderModeActive) "Done reordering" else "Reorder songs",
                        tint = if (reorderModeActive) palette.primary else palette.inkPrimary,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
            if (onRename != null || (hasCustomCover && onClearCover != null) || onDeletePlaylist != null) {
                Box {
                    IconButton(
                        onClick = { moreMenuOpen = true },
                        modifier = Modifier.testTag("playlist_more_menu")
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_ui_more_vert),
                            contentDescription = "Playlist options",
                            tint = palette.inkPrimary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = moreMenuOpen,
                        onDismissRequest = { moreMenuOpen = false },
                        shape = RoundedCornerShape(16.dp),
                        containerColor = if (palette.isLiquidGlass) Color(0xFF141418).copy(alpha = 0.92f) else palette.sheetSurface,
                        border = if (palette.isLiquidGlass) BorderStroke(1.dp, palette.cardBorderBrush()) else null
                    ) {
                        if (onRename != null) {
                            DropdownMenuItem(
                                text = { Text("Rename playlist", color = palette.inkPrimary) },
                                leadingIcon = { Icon(painterResource(R.drawable.ic_ui_edit), null, tint = palette.inkSecondary) },
                                onClick = {
                                    moreMenuOpen = false
                                    onRename()
                                }
                            )
                        }
                        if (hasCustomCover && onClearCover != null) {
                            DropdownMenuItem(
                                text = { Text("Reset cover photo", color = palette.inkPrimary) },
                                leadingIcon = { Icon(painterResource(R.drawable.ic_ui_restart_alt), null, tint = palette.inkSecondary) },
                                onClick = {
                                    moreMenuOpen = false
                                    onClearCover()
                                }
                            )
                        }
                        if (onDeletePlaylist != null) {
                            HorizontalDivider(color = palette.borderSubtle, modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
                            DropdownMenuItem(
                                text = { Text("Delete playlist", color = palette.error) },
                                leadingIcon = { Icon(painterResource(R.drawable.ic_ui_delete_outline), null, tint = palette.error) },
                                onClick = {
                                    moreMenuOpen = false
                                    onDeletePlaylist()
                                }
                            )
                        }
                    }
                }
            }
        },
        allowReorder = onMoveTrack != null,
        reorderModeActive = reorderModeActive,
        onMoveTrackUp = if (onMoveTrack != null) { idx -> onMoveTrack(idx, idx - 1) } else null,
        onMoveTrackDown = if (onMoveTrack != null) { idx -> onMoveTrack(idx, idx + 1) } else null,
        onToggleFavorite = onToggleFavorite,
        onEnqueueNext = onEnqueueNext,
        onRemoveTrack = onRemoveTrack,
        removeLabel = if (isFavorites) "Remove from favorites" else "Remove from playlist"
    )

    if (showAddSongsDialog && onAddTracks != null) {
        val existingUris = remember(tracks) { tracks.map { it.uri }.toSet() }
        val trackByUri = remember(allTracks) { allTracks.associateBy { it.uri } }
        val pickerItems = remember(allTracks, existingUris) {
            allTracks.map { t ->
                SelectableMediaRow(
                    key = t.uri,
                    title = t.title,
                    subtitle = "${t.artist} • ${t.folderName}",
                    artworkUri = t.albumArtUri,
                    trailingBadge = formatDuration(t.durationMs),
                    alreadyAdded = t.uri in existingUris
                )
            }
        }
        SearchableMultiPickerSheet(
            title = "Add to $title",
            subtitle = "${allTracks.count { it.uri !in existingUris }} songs available",
            items = pickerItems,
            confirmLabel = { count -> if (count == 0) "Add Songs" else "Add $count ${if (count == 1) "Song" else "Songs"}" },
            onDismiss = { showAddSongsDialog = false },
            onConfirm = { uris ->
                val chosen = uris.mapNotNull { trackByUri[it] }
                if (chosen.isNotEmpty()) onAddTracks(chosen)
                showAddSongsDialog = false
            }
        )
    }
}
