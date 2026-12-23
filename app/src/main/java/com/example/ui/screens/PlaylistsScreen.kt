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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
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
import androidx.compose.ui.text.font.FontWeight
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
    bottomContentPadding: Dp,
    onCreatePlaylist: (String) -> Unit,
    onRenamePlaylist: (Long, String) -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onRemoveTrackFromPlaylist: (Long, String) -> Unit,
    onAddTracksToPlaylist: (Long, List<Track>) -> Unit = { _, _ -> },
    onSetPlaylistCover: (Long, Uri) -> Unit = { _, _ -> },
    onClearPlaylistCover: (Long) -> Unit = {},
    onToggleFavorite: (Track) -> Unit = {},
    onPlayTracks: (List<Track>, Int) -> Unit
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
                    // Favorites spotlight card
                    item(key = "favorites_card") {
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
        } else {
            // Dedicated Full-Screen Playlist Page
            when (target) {
                is OpenPlaylistTarget.Custom -> {
                    val freshPl = playlists.firstOrNull { it.id == target.id }
                    if (freshPl == null) {
                        openTarget = null
                    } else {
                        val plTracks = freshPl.trackUris.mapNotNull { trackByUri[it] }
                        PlaylistDetailPage(
                            title = freshPl.name,
                            subtitle = "${plTracks.size} ${if (plTracks.size == 1) "song" else "songs"}",
                            coverArtUri = freshPl.coverArtUri ?: plTracks.firstOrNull()?.albumArtUri,
                            hasCustomCover = freshPl.coverArtUri != null,
                            tracks = plTracks,
                            allTracks = allTracks,
                            isFavorites = false,
                            bottomContentPadding = bottomContentPadding,
                            onBack = { openTarget = null },
                            onPlayAll = { idx -> onPlayTracks(plTracks, idx) },
                            onShufflePlay = {
                                if (plTracks.isNotEmpty()) onPlayTracks(plTracks.shuffled(), 0)
                            },
                            onPickCover = { uri -> onSetPlaylistCover(freshPl.id, uri) },
                            onClearCover = { onClearPlaylistCover(freshPl.id) },
                            onRename = { renameTarget = freshPl },
                            onDeletePlaylist = {
                                onDeletePlaylist(freshPl.id)
                                openTarget = null
                            },
                            onAddTracks = { chosen -> onAddTracksToPlaylist(freshPl.id, chosen) },
                            onRemoveTrack = { track -> onRemoveTrackFromPlaylist(freshPl.id, track.uri) }
                        )
                    }
                }
                OpenPlaylistTarget.Favorites -> {
                    PlaylistDetailPage(
                        title = "Favorites",
                        subtitle = "${favoriteTracks.size} loved ${if (favoriteTracks.size == 1) "song" else "songs"}",
                        coverArtUri = favoriteTracks.firstOrNull()?.albumArtUri,
                        hasCustomCover = false,
                        tracks = favoriteTracks,
                        allTracks = allTracks,
                        isFavorites = true,
                        bottomContentPadding = bottomContentPadding,
                        onBack = { openTarget = null },
                        onPlayAll = { idx -> onPlayTracks(favoriteTracks, idx) },
                        onShufflePlay = {
                            if (favoriteTracks.isNotEmpty()) onPlayTracks(favoriteTracks.shuffled(), 0)
                        },
                        onPickCover = null,
                        onClearCover = null,
                        onRename = null,
                        onDeletePlaylist = null,
                        onAddTracks = null,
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
            containerColor = palette.surfaceRaised,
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
}

@Composable
private fun PlaylistDetailPage(
    title: String,
    subtitle: String,
    coverArtUri: String?,
    hasCustomCover: Boolean,
    tracks: List<Track>,
    allTracks: List<Track>,
    isFavorites: Boolean,
    bottomContentPadding: Dp,
    onBack: () -> Unit,
    onPlayAll: (Int) -> Unit,
    onShufflePlay: () -> Unit,
    onPickCover: ((Uri) -> Unit)?,
    onClearCover: (() -> Unit)?,
    onRename: (() -> Unit)?,
    onDeletePlaylist: (() -> Unit)?,
    onAddTracks: ((List<Track>) -> Unit)?,
    onRemoveTrack: (Track) -> Unit
) {
    val palette = LocalTempoPalette.current
    var showAddSongsDialog by remember { mutableStateOf(false) }

    BackHandler(onBack = onBack)

    val coverPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickCover?.invoke(uri)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
    ) {
        // Top App Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("playlist_detail_back")
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to playlists", tint = palette.inkPrimary)
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = palette.inkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (onRename != null) {
                IconButton(onClick = onRename) {
                    Icon(Icons.Rounded.Edit, "Rename", tint = palette.inkSecondary)
                }
            }
            if (onDeletePlaylist != null) {
                IconButton(onClick = onDeletePlaylist) {
                    Icon(Icons.Rounded.DeleteOutline, "Delete playlist", tint = palette.error.copy(alpha = 0.85f))
                }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(
                start = 18.dp,
                end = 18.dp,
                top = 6.dp,
                bottom = bottomContentPadding
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Hero Cover Artwork + Change Cover Photo Action
            item(key = "playlist_hero") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(196.dp)
                            .shadow(20.dp, RoundedCornerShape(26.dp), ambientColor = palette.primary, spotColor = palette.primary)
                            .clip(RoundedCornerShape(26.dp))
                            .background(palette.surfaceHigh)
                            .border(1.dp, palette.cardBorderBrush(palette.primary.copy(alpha = 0.45f)), RoundedCornerShape(26.dp))
                            .then(
                                if (onPickCover != null) {
                                    Modifier.clickable {
                                        coverPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }
                                } else Modifier
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isFavorites && coverArtUri == null) {
                            Box(
                                modifier = Modifier.fillMaxSize().background(palette.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Favorite, null, tint = palette.primary, modifier = Modifier.size(72.dp))
                            }
                        } else {
                            TempoArtwork(
                                artUri = coverArtUri,
                                contentDescription = title,
                                cornerRadius = 26.dp,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        if (onPickCover != null) {
                            Surface(
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = 0.68f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(10.dp)
                                    .size(40.dp)
                                    .testTag("playlist_change_cover_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.AddPhotoAlternate,
                                        contentDescription = "Add playlist cover picture",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.inkPrimary,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.inkSecondary
                    )
                    if (onPickCover != null) {
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            TextButton(
                                onClick = {
                                    coverPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                            ) {
                                Icon(Icons.Rounded.AddPhotoAlternate, null, tint = palette.primary, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (hasCustomCover) "Change Photo" else "Add Cover Photo", color = palette.primary)
                            }
                            if (hasCustomCover && onClearCover != null) {
                                TextButton(onClick = onClearCover) {
                                    Text("Reset", color = palette.inkMuted)
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { if (tracks.isNotEmpty()) onPlayAll(0) },
                            enabled = tracks.isNotEmpty(),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.primary,
                                contentColor = palette.onPrimary
                            ),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null)
                            Spacer(Modifier.width(4.dp))
                            Text("Play All")
                        }
                        OutlinedButton(
                            onClick = onShufflePlay,
                            enabled = tracks.isNotEmpty(),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, palette.border),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.inkPrimary),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.Rounded.Shuffle, null)
                            Spacer(Modifier.width(4.dp))
                            Text("Shuffle")
                        }
                    }
                    if (onAddTracks != null) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { showAddSongsDialog = true },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, palette.primary.copy(alpha = 0.45f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .testTag("playlist_add_songs_button")
                        ) {
                            Icon(Icons.Rounded.LibraryAdd, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add Songs")
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }

            if (tracks.isEmpty()) {
                item(key = "playlist_empty") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        TempoBreathingEmptyEmblem(icon = Icons.Rounded.QueueMusic, accentColor = palette.primary)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = if (isFavorites) "Tap the heart on any song to collect favorites here."
                            else "No songs yet — tap Add Songs above to fill this playlist.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.inkSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                itemsIndexed(tracks, key = { idx, t -> "${t.id}_$idx" }) { idx, track ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = palette.surface,
                        border = BorderStroke(1.dp, palette.cardBorderBrush()),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onPlayAll(idx) }
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TempoArtwork(
                                artUri = track.albumArtUri,
                                contentDescription = track.title,
                                cornerRadius = 10.dp,
                                modifier = Modifier.size(46.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    track.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = palette.inkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    track.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.inkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(formatDuration(track.durationMs), style = MonoTimeStyle, color = palette.inkMuted)
                            IconButton(onClick = { onRemoveTrack(track) }) {
                                Icon(
                                    imageVector = if (isFavorites) Icons.Rounded.Favorite else Icons.Rounded.RemoveCircleOutline,
                                    contentDescription = if (isFavorites) "Remove from favorites" else "Remove from playlist",
                                    tint = if (isFavorites) palette.primary else palette.inkMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddSongsDialog && onAddTracks != null) {
        val existingUris = remember(tracks) { tracks.map { it.uri }.toSet() }
        val candidates = remember(allTracks, existingUris) {
            allTracks.filterNot { it.uri in existingUris }
        }
        val selectedUris = remember { mutableStateListOf<String>() }
        var search by remember { mutableStateOf("") }
        val filtered = remember(candidates, search) {
            val q = search.trim().lowercase()
            if (q.isEmpty()) candidates
            else candidates.filter {
                it.title.lowercase().contains(q) || it.artist.lowercase().contains(q)
            }
        }

        AlertDialog(
            onDismissRequest = { showAddSongsDialog = false },
            containerColor = palette.surfaceRaised,
            title = { Text("Add Songs", color = palette.inkPrimary) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("Search tracks...", color = palette.inkMuted) },
                        leadingIcon = { Icon(Icons.Rounded.Search, null, tint = palette.inkMuted) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    if (filtered.isEmpty()) {
                        Text(
                            text = if (candidates.isEmpty()) "All songs are already in this playlist."
                            else "No matching songs found.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.inkMuted,
                            modifier = Modifier.padding(vertical = 18.dp)
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(300.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(filtered, key = { it.uri }) { track ->
                                val isChecked = track.uri in selectedUris
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (isChecked) palette.primaryContainer else palette.surface)
                                        .clickable {
                                            if (isChecked) selectedUris.remove(track.uri)
                                            else selectedUris.add(track.uri)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TempoArtwork(
                                        artUri = track.albumArtUri,
                                        contentDescription = track.title,
                                        cornerRadius = 8.dp,
                                        modifier = Modifier.size(38.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            track.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = palette.inkPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            track.artist,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.inkSecondary,
                                            maxLines = 1
                                        )
                                    }
                                    Icon(
                                        imageVector = if (isChecked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                        contentDescription = null,
                                        tint = if (isChecked) palette.primary else palette.inkMuted,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = selectedUris.isNotEmpty(),
                    onClick = {
                        val chosen = candidates.filter { it.uri in selectedUris }
                        onAddTracks(chosen)
                        showAddSongsDialog = false
                    }
                ) {
                    Text(
                        text = if (selectedUris.isEmpty()) "Add" else "Add (${selectedUris.size})",
                        color = if (selectedUris.isNotEmpty()) palette.primary else palette.inkMuted
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddSongsDialog = false }) {
                    Text("Cancel", color = palette.inkSecondary)
                }
            }
        )
    }
}
