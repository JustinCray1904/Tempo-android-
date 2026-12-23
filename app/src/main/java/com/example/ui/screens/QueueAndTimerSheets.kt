package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.Track
import com.example.data.model.formatDuration
import com.example.ui.components.AnimatedEqualizerBars
import com.example.ui.components.SearchableMultiPickerSheet
import com.example.ui.components.SelectableMediaRow
import com.example.ui.components.TempoArtwork
import com.example.ui.theme.LocalTempoPalette
import com.example.ui.theme.MonoTimeStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(
    queue: List<Track>,
    currentIndex: Int,
    isPlaying: Boolean,
    allLibraryTracks: List<Track> = emptyList(),
    onDismiss: () -> Unit,
    onJumpToIndex: (Int) -> Unit,
    onMoveItem: (Int, Int) -> Unit,
    onRemoveIndex: (Int) -> Unit,
    onAddTracksToQueue: (List<Track>) -> Unit = {},
    onClearQueue: () -> Unit,
    onSaveAsPlaylist: (String) -> Unit
) {
    val palette = LocalTempoPalette.current
    var saveDialogOpen by remember { mutableStateOf(false) }
    var showAddTracksPicker by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.surfaceRaised
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 26.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Up Next", style = MaterialTheme.typography.headlineSmall, color = palette.inkPrimary)
                    Text("${queue.size} queued", style = MaterialTheme.typography.bodySmall, color = palette.inkSecondary)
                }
                if (allLibraryTracks.isNotEmpty()) {
                    IconButton(
                        onClick = { showAddTracksPicker = true },
                        modifier = Modifier.testTag("queue_add_songs_button")
                    ) {
                        Icon(Icons.Rounded.Add, "Add songs to queue", tint = palette.primary)
                    }
                }
                if (queue.isNotEmpty()) {
                    IconButton(onClick = { saveDialogOpen = true }) {
                        Icon(Icons.Rounded.PlaylistAdd, "Save queue as playlist", tint = palette.primary)
                    }
                    IconButton(onClick = onClearQueue) {
                        Icon(Icons.Rounded.DeleteSweep, "Clear queue", tint = palette.error.copy(alpha = 0.85f))
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            if (queue.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "Queue is empty.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.inkMuted
                    )
                    if (allLibraryTracks.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = { showAddTracksPicker = true },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, palette.primary.copy(alpha = 0.5f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.primary),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("queue_empty_add_button")
                        ) {
                            Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add Music to Queue")
                        }
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.height(380.dp)
                ) {
                    itemsIndexed(queue, key = { idx, t -> "${t.id}_$idx" }) { idx, track ->
                        val active = idx == currentIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (active) palette.primaryContainer else palette.surface)
                                .clickable { onJumpToIndex(idx) }
                                .padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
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
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (active) palette.primary else palette.inkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = track.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.inkSecondary,
                                    maxLines = 1
                                )
                            }
                            if (active) {
                                AnimatedEqualizerBars(isPlaying = isPlaying, color = palette.primary)
                                Spacer(Modifier.width(4.dp))
                            }
                            if (idx > 0) {
                                IconButton(onClick = { onMoveItem(idx, idx - 1) }) {
                                    Icon(Icons.Rounded.ArrowUpward, "Move up", tint = palette.inkMuted, modifier = Modifier.size(18.dp))
                                }
                            }
                            if (idx < queue.lastIndex) {
                                IconButton(onClick = { onMoveItem(idx, idx + 1) }) {
                                    Icon(Icons.Rounded.ArrowDownward, "Move down", tint = palette.inkMuted, modifier = Modifier.size(18.dp))
                                }
                            }
                            IconButton(onClick = { onRemoveIndex(idx) }) {
                                Icon(Icons.Rounded.Close, "Remove from queue", tint = palette.inkMuted, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddTracksPicker) {
        val trackByUri = remember(allLibraryTracks) { allLibraryTracks.associateBy { it.uri } }
        val pickerItems = remember(allLibraryTracks) {
            allLibraryTracks.map { t ->
                SelectableMediaRow(
                    key = t.uri,
                    title = t.title,
                    subtitle = "${t.artist} • ${t.folderName}",
                    artworkUri = t.albumArtUri,
                    trailingBadge = formatDuration(t.durationMs),
                    alreadyAdded = false
                )
            }
        }
        SearchableMultiPickerSheet(
            title = "Add to Queue",
            subtitle = "Choose songs to play next",
            items = pickerItems,
            confirmLabel = { count -> if (count == 0) "Queue Next" else "Queue $count Next" },
            onDismiss = { showAddTracksPicker = false },
            onConfirm = { uris ->
                val chosen = uris.mapNotNull { trackByUri[it] }
                if (chosen.isNotEmpty()) onAddTracksToQueue(chosen)
                showAddTracksPicker = false
            }
        )
    }

    if (saveDialogOpen) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { saveDialogOpen = false },
            containerColor = palette.surfaceRaised,
            title = { Text("Save Queue as Playlist", color = palette.inkPrimary) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text("Playlist name", color = palette.inkMuted) },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (name.isNotBlank()) {
                        onSaveAsPlaylist(name.trim())
                        saveDialogOpen = false
                    }
                }) { Text("Save", color = palette.primary) }
            },
            dismissButton = {
                TextButton(onClick = { saveDialogOpen = false }) { Text("Cancel", color = palette.inkSecondary) }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerSheet(
    remainingMs: Long?,
    endOfTrack: Boolean,
    onDismiss: () -> Unit,
    onSelectMinutes: (Int) -> Unit,
    onSelectEndOfTrack: () -> Unit,
    onCancel: () -> Unit
) {
    val palette = LocalTempoPalette.current
    val options = listOf(10, 15, 30, 45, 60, 90)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceRaised
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bedtime, null, tint = palette.primary, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Sleep Timer", style = MaterialTheme.typography.headlineSmall, color = palette.inkPrimary)
                    Text(
                        text = when {
                            endOfTrack -> "Pausing softly at end of track"
                            remainingMs != null -> "Fading out in ${formatDuration(remainingMs)}"
                            else -> "Gently fades volume over the final 5 seconds"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (remainingMs != null || endOfTrack) palette.primary else palette.inkSecondary
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            options.chunked(3).forEach { row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    row.forEach { mins ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = palette.surface,
                            border = BorderStroke(1.dp, palette.cardBorderBrush()),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    onSelectMinutes(mins)
                                    onDismiss()
                                }
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("$mins min", style = MonoTimeStyle, color = palette.inkPrimary)
                            }
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (endOfTrack) palette.primaryContainer else palette.surface,
                border = BorderStroke(1.dp, if (endOfTrack) palette.primary else palette.border),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                        onSelectEndOfTrack()
                        onDismiss()
                    }
            ) {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "End of current track",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (endOfTrack) palette.primary else palette.inkPrimary
                    )
                }
            }

            if (remainingMs != null || endOfTrack) {
                Spacer(Modifier.height(10.dp))
                TextButton(
                    onClick = {
                        onCancel()
                        onDismiss()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("Turn off timer", color = palette.error)
                }
            }
        }
    }
}
