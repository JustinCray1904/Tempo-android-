package com.example.ui.screens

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.PlaylistSummary
import com.example.data.model.Track
import com.example.data.model.formatDuration
import com.example.ui.components.TempoArtwork
import com.example.ui.components.TempoBreathingEmptyEmblem
import com.example.ui.motion.tempoPressScale
import androidx.compose.ui.graphics.Color
import com.example.ui.theme.LocalTempoPalette
import com.example.ui.theme.MonoTimeStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistsScreen(
    playlists: List<PlaylistSummary>,
    allTracks: List<Track>,
    bottomContentPadding: Dp,
    onCreatePlaylist: (String) -> Unit,
    onRenamePlaylist: (Long, String) -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onRemoveTrackFromPlaylist: (Long, String) -> Unit,
    onPlayTracks: (List<Track>, Int) -> Unit
) {
    val palette = LocalTempoPalette.current
    var createDialogOpen by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<PlaylistSummary?>(null) }
    var openPlaylist by remember { mutableStateOf<PlaylistSummary?>(null) }
    var showFavoritesSheet by remember { mutableStateOf(false) }

    val favoriteTracks = remember(allTracks) { allTracks.filter { it.isFavorite } }
    val trackByUri = remember(allTracks) { allTracks.associateBy { it.uri } }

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
                Icon(Icons.Rounded.Add, "Create playlist", tint = palette.primary, modifier = Modifier.size(26.dp))
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 4.dp,
                bottom = bottomContentPadding
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Liked / Favorites spotlight card
            item(key = "favorites_card") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = palette.primaryContainer,
                    border = BorderStroke(1.dp, palette.cardBorderBrush(palette.primary)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .tempoPressScale(targetScale = 0.97f)
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { showFavoritesSheet = true }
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
                            Icon(Icons.Rounded.Favorite, null, tint = palette.onPrimary, modifier = Modifier.size(26.dp))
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
                                Icon(Icons.Rounded.PlayArrow, "Play favorites", tint = palette.primary, modifier = Modifier.size(28.dp))
                            }
                        }
                    }
                }
            }

            if (playlists.isEmpty()) {
                item(key = "empty_playlists") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp, horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        TempoBreathingEmptyEmblem(icon = Icons.Rounded.QueueMusic, accentColor = palette.primary)
                        Spacer(Modifier.height(16.dp))
                        Text(
                            "Build your first playlist",
                            style = MaterialTheme.typography.headlineSmall,
                            color = palette.inkPrimary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Curate late-night slowed mixes, workout queues, or album collections offline.",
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
                            Icon(Icons.Rounded.Add, null)
                            Spacer(Modifier.width(6.dp))
                            Text("New Playlist")
                        }
                    }
                }
            } else {
                items(playlists, key = { it.id }) { pl ->
                    val plTracks = pl.trackUris.mapNotNull { trackByUri[it] }
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = palette.surface,
                        border = BorderStroke(1.dp, palette.cardBorderBrush()),
                        modifier = Modifier
                            .fillMaxWidth()
                            .tempoPressScale(targetScale = 0.97f)
                            .clip(RoundedCornerShape(18.dp))
                            .clickable { openPlaylist = pl }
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
                                Text(pl.name, style = MaterialTheme.typography.titleMedium, color = palette.inkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${pl.trackCount} ${if (pl.trackCount == 1) "track" else "tracks"}", style = MaterialTheme.typography.bodySmall, color = palette.inkSecondary)
                            }
                            IconButton(onClick = { renameTarget = pl }) {
                                Icon(Icons.Rounded.Edit, "Rename playlist", tint = palette.inkSecondary, modifier = Modifier.size(19.dp))
                            }
                            IconButton(onClick = { onDeletePlaylist(pl.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, "Delete playlist", tint = palette.error.copy(alpha = 0.85f), modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (createDialogOpen) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { createDialogOpen = false },
            containerColor = palette.surfaceRaised,
            title = { Text("New Playlist", color = palette.inkPrimary) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text("e.g. Late Night Daycore", color = palette.inkMuted) },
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
            containerColor = palette.surfaceRaised,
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

    openPlaylist?.let { snapshotPl ->
        val freshPl = playlists.firstOrNull { it.id == snapshotPl.id } ?: snapshotPl
        val plTracks = freshPl.trackUris.mapNotNull { trackByUri[it] }
        PlaylistDetailSheet(
            title = freshPl.name,
            tracks = plTracks,
            onDismiss = { openPlaylist = null },
            onPlayAll = { idx ->
                onPlayTracks(plTracks, idx)
                openPlaylist = null
            },
            onShufflePlay = {
                if (plTracks.isNotEmpty()) {
                    onPlayTracks(plTracks.shuffled(), 0)
                    openPlaylist = null
                }
            },
            onRemoveTrack = { uri -> onRemoveTrackFromPlaylist(freshPl.id, uri) }
        )
    }

    if (showFavoritesSheet) {
        PlaylistDetailSheet(
            title = "Favorites",
            tracks = favoriteTracks,
            onDismiss = { showFavoritesSheet = false },
            onPlayAll = { idx ->
                onPlayTracks(favoriteTracks, idx)
                showFavoritesSheet = false
            },
            onShufflePlay = {
                if (favoriteTracks.isNotEmpty()) {
                    onPlayTracks(favoriteTracks.shuffled(), 0)
                    showFavoritesSheet = false
                }
            },
            onRemoveTrack = null
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistDetailSheet(
    title: String,
    tracks: List<Track>,
    onDismiss: () -> Unit,
    onPlayAll: (Int) -> Unit,
    onShufflePlay: () -> Unit,
    onRemoveTrack: ((String) -> Unit)?
) {
    val palette = LocalTempoPalette.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.surfaceRaised
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 26.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, color = palette.inkPrimary)
            Text("${tracks.size} tracks", style = MaterialTheme.typography.bodySmall, color = palette.inkSecondary)
            Spacer(Modifier.height(14.dp))
            if (tracks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No songs added yet.", style = MaterialTheme.typography.bodyMedium, color = palette.inkMuted)
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { onPlayAll(0) },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = palette.onPrimary),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Play All")
                    }
                    OutlinedButton(
                        onClick = onShufflePlay,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, palette.border),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.inkPrimary),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Shuffle, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Shuffle")
                    }
                }
                Spacer(Modifier.height(12.dp))
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.height(300.dp)
                ) {
                    itemsIndexed(tracks, key = { _, t -> t.id }) { idx, track ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.surface)
                                .clickable { onPlayAll(idx) }
                                .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TempoArtwork(
                                artUri = track.albumArtUri,
                                contentDescription = track.title,
                                cornerRadius = 8.dp,
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(track.title, style = MaterialTheme.typography.titleMedium, color = palette.inkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(track.artist, style = MaterialTheme.typography.bodySmall, color = palette.inkSecondary, maxLines = 1)
                            }
                            Text(formatDuration(track.durationMs), style = MonoTimeStyle, color = palette.inkMuted)
                            if (onRemoveTrack != null) {
                                IconButton(onClick = { onRemoveTrack(track.uri) }) {
                                    Icon(Icons.Rounded.RemoveCircleOutline, "Remove from playlist", tint = palette.inkMuted, modifier = Modifier.size(19.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
