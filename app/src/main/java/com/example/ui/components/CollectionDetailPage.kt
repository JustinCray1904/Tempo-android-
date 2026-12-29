package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.Track
import com.example.data.model.formatDuration
import com.example.ui.motion.LocalMotionConfig
import com.example.ui.motion.tempoPressScale
import com.example.ui.theme.CoverPalette
import com.example.ui.theme.LocalTempoPalette
import com.example.ui.theme.MonoTimeStyle

/**
 * Shared detail page layout used for Playlists, Favorites, Albums, and Artists.
 * Matches the Phase 3 reference layout:
 * - Back and Search at the top
 * - Circular cover beside type/count metadata, bold name, artist/subtitle, and action icons
 * - Full-width Play (dark) and Shuffle (light) buttons
 * - Boxless numbered song list with soft highlight + animated equalizer bars on the playing row
 */
@Composable
fun CollectionDetailPage(
    typeLabel: String,
    metaSummary: String,
    title: String,
    subtitle: String,
    coverArtUri: String?,
    tracks: List<Track>,
    currentTrackUri: String?,
    isPlaying: Boolean,
    bottomContentPadding: Dp,
    onBack: () -> Unit,
    onPlayTrack: (List<Track>, Int) -> Unit,
    onShufflePlay: (List<Track>) -> Unit,
    coverTrackHash: String? = null,
    coverRevision: Int = 0,
    isFavoritesHero: Boolean = false,
    onCoverClick: (() -> Unit)? = null,
    backTestTag: String = "collection_detail_back",
    searchTestTag: String = "collection_detail_search",
    emptyTitle: String = "No songs here yet",
    emptyMessage: String = "Add songs to start listening.",
    actionIcons: @Composable () -> Unit = {},
    allowReorder: Boolean = false,
    reorderModeActive: Boolean = false,
    onMoveTrackUp: ((Int) -> Unit)? = null,
    onMoveTrackDown: ((Int) -> Unit)? = null,
    onToggleFavorite: ((Track) -> Unit)? = null,
    onRemoveTrack: ((Track) -> Unit)? = null,
    removeLabel: String = "Remove from playlist",
    onAddToPlaylist: ((Track) -> Unit)? = null,
    onEnqueueNext: ((Track) -> Unit)? = null,
    onShareTrack: ((Track) -> Unit)? = null,
    onTrackDetails: ((Track) -> Unit)? = null,
    trackSubtitleOverride: ((Track) -> String?)? = null
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val haptics = LocalHapticFeedback.current
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    BackHandler(onBack = onBack)

    val displayedTracks = remember(tracks, searchQuery) {
        filterDetailTracks(tracks, searchQuery)
    }
    val trackKeys = remember(displayedTracks) {
        val counts = HashMap<String, Int>(displayedTracks.size)
        displayedTracks.map { t ->
            val base = "${t.id}_${t.uri}"
            val occurrence = counts.getOrDefault(base, 0)
            counts[base] = occurrence + 1
            if (occurrence == 0) base else "${base}#$occurrence"
        }
    }
    val canReorderVisible = allowReorder && reorderModeActive && searchQuery.isBlank()

    val pageBg = if (palette.isLiquidGlass) {
        lerp(Color(0xFF12131A), palette.background.copy(alpha = 1f), 0.20f).copy(alpha = 1f)
    } else {
        palette.background
    }
    val playContainer = if (palette.isLight) palette.darkSurface else palette.primary
    val playContent = CoverPalette.ensureContrast(
        if (palette.isLight) palette.onDarkSurface else palette.onPrimary,
        playContainer,
        4.5
    )
    val shuffleContainer = when {
        palette.isLight -> palette.surfaceRaised
        palette.isLiquidGlass -> Color(0xFF262938)
        else -> palette.surfaceHigh
    }
    val shuffleContent = CoverPalette.ensureContrast(
        if (palette.isLight) palette.inkPrimary else Color.White,
        shuffleContainer,
        4.5
    )
    val detailPrimaryInk = CoverPalette.ensureContrast(palette.inkPrimary, pageBg, 4.5)
    val detailSecondaryInk = CoverPalette.ensureContrast(palette.inkSecondary, pageBg, 4.5)
    val heroShape = RoundedCornerShape(18.dp)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBg)
    ) {
        // Top Bar: Back & Search
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = {
                    motion.tick(haptics)
                    onBack()
                },
                modifier = Modifier.testTag(backTestTag)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_ui_arrow_back),
                    contentDescription = "Back",
                    tint = palette.inkPrimary,
                    modifier = Modifier.size(23.dp)
                )
            }

            IconButton(
                onClick = {
                    motion.tick(haptics)
                    searchOpen = !searchOpen
                    if (!searchOpen) searchQuery = ""
                },
                modifier = Modifier.testTag(searchTestTag)
            ) {
                Icon(
                    painter = painterResource(if (searchOpen) R.drawable.ic_ui_close else R.drawable.ic_ui_search),
                    contentDescription = if (searchOpen) "Close search" else "Search songs",
                    tint = palette.inkPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = searchOpen,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Filter songs in $title...", color = palette.inkMuted) },
                leadingIcon = {
                    Icon(painterResource(R.drawable.ic_ui_search), null, tint = palette.inkSecondary, modifier = Modifier.size(20.dp))
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(painterResource(R.drawable.ic_ui_close), "Clear search", tint = palette.inkSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.primary,
                    unfocusedBorderColor = palette.border,
                    focusedContainerColor = palette.surface,
                    unfocusedContainerColor = palette.surface,
                    focusedTextColor = palette.inkPrimary,
                    unfocusedTextColor = palette.inkPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp)
                    .testTag("${searchTestTag}_input")
            )
        }

        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val isTwoPaneLandscape = maxWidth >= 600.dp && maxWidth > maxHeight * 1.15f

            val coverBlock: @Composable (Dp) -> Unit = { coverSize ->
                Box(
                    modifier = Modifier
                        .size(coverSize)
                        .shadow(
                            elevation = if (palette.isCleanLight) 8.dp else 12.dp,
                            shape = heroShape,
                            ambientColor = if (palette.isCleanLight) Color.Black.copy(alpha = 0.14f) else palette.primary.copy(alpha = 0.35f),
                            spotColor = if (palette.isCleanLight) Color.Black.copy(alpha = 0.14f) else palette.primary.copy(alpha = 0.35f)
                        )
                        .clip(heroShape)
                        .background(palette.surfaceHigh)
                        .then(
                            if (onCoverClick != null) Modifier.clickable(onClick = onCoverClick) else Modifier
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (isFavoritesHero && coverArtUri == null && coverTrackHash == null) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(palette.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_ui_favorite),
                                contentDescription = title,
                                tint = palette.primary,
                                modifier = Modifier.size(coverSize * 0.42f)
                            )
                        }
                    } else {
                        TempoArtwork(
                            artUri = coverArtUri,
                            trackHash = coverTrackHash,
                            revision = coverRevision,
                            contentDescription = title,
                            cornerRadius = 18.dp,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }

            val actionButtonsRow: @Composable () -> Unit = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = {
                            if (tracks.isNotEmpty()) {
                                motion.tick(haptics)
                                onPlayTrack(tracks, 0)
                            }
                        },
                        enabled = tracks.isNotEmpty(),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = playContainer,
                            contentColor = playContent,
                            disabledContainerColor = playContainer.copy(alpha = 0.4f),
                            disabledContentColor = playContent.copy(alpha = 0.6f)
                        ),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .tempoPressScale()
                            .testTag("collection_play_button")
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_ui_play_circle_outline),
                            contentDescription = null,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            text = "Play",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = shuffleContainer,
                        border = if (palette.isLiquidGlass) BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)) else null,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .tempoPressScale()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(enabled = tracks.isNotEmpty()) {
                                motion.tick(haptics)
                                onShufflePlay(tracks)
                            }
                            .testTag("collection_shuffle_button")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_ui_shuffle),
                                contentDescription = null,
                                tint = if (tracks.isNotEmpty()) shuffleContent else shuffleContent.copy(alpha = 0.45f),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = "Shuffle",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = if (tracks.isNotEmpty()) shuffleContent else shuffleContent.copy(alpha = 0.45f),
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            val metaColumn: @Composable (Modifier) -> Unit = { colMod ->
                Column(
                    modifier = colMod,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = listOf(typeLabel, metaSummary).filter { it.isNotBlank() }.joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = detailSecondaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = detailPrimaryInk,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                textDecoration = TextDecoration.Underline
                            ),
                            color = detailSecondaryInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(0.dp)
                    ) {
                        actionIcons()
                    }
                }
            }

            if (isTwoPaneLandscape) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(0.42f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(start = 20.dp, top = 6.dp, bottom = bottomContentPadding),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            coverBlock(108.dp)
                            metaColumn(Modifier.weight(1f))
                        }
                        actionButtonsRow()
                    }

                    LazyColumn(
                        modifier = Modifier.weight(0.58f).fillMaxHeight(),
                        contentPadding = PaddingValues(
                            start = 4.dp,
                            end = 20.dp,
                            top = 4.dp,
                            bottom = bottomContentPadding
                        ),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (displayedTracks.isEmpty()) {
                            item(key = "collection_empty") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 32.dp, horizontal = 16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    TempoBreathingEmptyEmblem(iconRes = R.drawable.ic_ui_queue_music, accentColor = palette.primary)
                                    Spacer(Modifier.height(12.dp))
                                    Text(
                                        text = if (searchQuery.isNotBlank()) "No matching songs" else emptyTitle,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = detailPrimaryInk,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = if (searchQuery.isNotBlank()) "Try a different title or artist." else emptyMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = detailSecondaryInk,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        } else {
                            itemsIndexed(
                                items = displayedTracks,
                                key = { idx, _ -> trackKeys[idx] }
                            ) { idx, track ->
                                val isCurrent = track.uri == currentTrackUri
                                val originalIndex = if (searchQuery.isBlank()) idx else tracks.indexOfFirst { it.uri == track.uri }.coerceAtLeast(0)
                                val rowAnimModifier = if (motion.enableSpringPhysics) {
                                    Modifier.animateItem(
                                        fadeInSpec = tween(durationMillis = 160),
                                        placementSpec = spring(dampingRatio = 0.85f, stiffness = 520f),
                                        fadeOutSpec = tween(durationMillis = 120)
                                    )
                                } else {
                                    Modifier
                                }
                                NumberedTrackRow(
                                    index = originalIndex,
                                    track = track,
                                    isCurrent = isCurrent,
                                    isPlaying = isPlaying && isCurrent,
                                    pageBg = pageBg,
                                    reorderMode = canReorderVisible,
                                    canMoveUp = canReorderVisible && originalIndex > 0 && onMoveTrackUp != null,
                                    canMoveDown = canReorderVisible && originalIndex < tracks.lastIndex && onMoveTrackDown != null,
                                    onMoveUp = { onMoveTrackUp?.invoke(originalIndex) },
                                    onMoveDown = { onMoveTrackDown?.invoke(originalIndex) },
                                    onClick = { onPlayTrack(displayedTracks, idx) },
                                    onToggleFavorite = onToggleFavorite?.let { cb -> { cb(track) } },
                                    onAddToPlaylist = onAddToPlaylist?.let { cb -> { cb(track) } },
                                    onEnqueueNext = onEnqueueNext?.let { cb -> { cb(track) } },
                                    onShare = onShareTrack?.let { cb -> { cb(track) } },
                                    onDetails = onTrackDetails?.let { cb -> { cb(track) } },
                                    onRemove = onRemoveTrack?.let { cb -> { cb(track) } },
                                    removeLabel = removeLabel,
                                    subtitleOverride = trackSubtitleOverride?.invoke(track),
                                    modifier = rowAnimModifier
                                )
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 20.dp,
                        end = 20.dp,
                        top = 8.dp,
                        bottom = bottomContentPadding
                    ),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // Hero Header: Rounded-square Cover + Metadata + Action Icons
                    item(key = "collection_hero") {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                coverBlock(116.dp)
                                Spacer(Modifier.width(18.dp))
                                metaColumn(Modifier.weight(1f))
                            }
                            Spacer(Modifier.height(22.dp))
                            actionButtonsRow()
                            Spacer(Modifier.height(14.dp))
                        }
                    }

                    if (displayedTracks.isEmpty()) {
                        item(key = "collection_empty") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 40.dp, horizontal = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                TempoBreathingEmptyEmblem(iconRes = R.drawable.ic_ui_queue_music, accentColor = palette.primary)
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = if (searchQuery.isNotBlank()) "No matching songs" else emptyTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = detailPrimaryInk,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = if (searchQuery.isNotBlank()) "Try a different title or artist." else emptyMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = detailSecondaryInk,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = displayedTracks,
                            key = { idx, _ -> trackKeys[idx] }
                        ) { idx, track ->
                            val isCurrent = track.uri == currentTrackUri
                            val originalIndex = if (searchQuery.isBlank()) idx else tracks.indexOfFirst { it.uri == track.uri }.coerceAtLeast(0)
                            val rowAnimModifier = if (motion.enableSpringPhysics) {
                                Modifier.animateItem(
                                    fadeInSpec = tween(durationMillis = 160),
                                    placementSpec = spring(dampingRatio = 0.85f, stiffness = 520f),
                                    fadeOutSpec = tween(durationMillis = 120)
                                )
                            } else {
                                Modifier
                            }
                            NumberedTrackRow(
                                index = originalIndex,
                                track = track,
                                isCurrent = isCurrent,
                                isPlaying = isPlaying && isCurrent,
                                pageBg = pageBg,
                                reorderMode = canReorderVisible,
                                canMoveUp = canReorderVisible && originalIndex > 0 && onMoveTrackUp != null,
                                canMoveDown = canReorderVisible && originalIndex < tracks.lastIndex && onMoveTrackDown != null,
                                onMoveUp = { onMoveTrackUp?.invoke(originalIndex) },
                                onMoveDown = { onMoveTrackDown?.invoke(originalIndex) },
                                onClick = { onPlayTrack(displayedTracks, idx) },
                                onToggleFavorite = onToggleFavorite?.let { cb -> { cb(track) } },
                                onAddToPlaylist = onAddToPlaylist?.let { cb -> { cb(track) } },
                                onEnqueueNext = onEnqueueNext?.let { cb -> { cb(track) } },
                                onShare = onShareTrack?.let { cb -> { cb(track) } },
                                onDetails = onTrackDetails?.let { cb -> { cb(track) } },
                                onRemove = onRemoveTrack?.let { cb -> { cb(track) } },
                                removeLabel = removeLabel,
                                subtitleOverride = trackSubtitleOverride?.invoke(track),
                                modifier = rowAnimModifier
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NumberedTrackRow(
    index: Int,
    track: Track,
    isCurrent: Boolean,
    isPlaying: Boolean,
    pageBg: Color,
    reorderMode: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onClick: () -> Unit,
    onToggleFavorite: (() -> Unit)?,
    onAddToPlaylist: (() -> Unit)?,
    onEnqueueNext: (() -> Unit)?,
    onShare: (() -> Unit)?,
    onDetails: (() -> Unit)?,
    onRemove: (() -> Unit)?,
    removeLabel: String,
    subtitleOverride: String? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalTempoPalette.current
    var menuOpen by remember { mutableStateOf(false) }

    val rowBg = when {
        !isCurrent -> Color.Transparent
        palette.isCleanLight -> palette.primary.copy(alpha = 0.08f)
        palette.isLight -> palette.primary.copy(alpha = 0.12f)
        else -> palette.primary.copy(alpha = 0.15f)
    }
    val effectiveBg = if (isCurrent) CoverPalette.compositeOver(rowBg, pageBg) else pageBg
    val activeTitleColor = CoverPalette.ensureContrast(
        palette.inkPrimary,
        effectiveBg,
        4.5
    )
    val rowSubColor = CoverPalette.ensureContrast(palette.inkSecondary, effectiveBg, 4.5)
    val eqColor = CoverPalette.ensureContrast(
        if (palette.isCleanLight) palette.inkPrimary else palette.primaryHighlight,
        effectiveBg,
        3.0
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(rowBg)
            .clickable(onClick = onClick)
            .padding(start = if (isCurrent) 4.dp else 10.dp, end = 2.dp, top = 10.dp, bottom = 10.dp)
            .testTag("detail_track_row_${track.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isCurrent) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(28.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(eqColor)
            )
            Spacer(Modifier.width(5.dp))
        }
        Box(
            modifier = Modifier.width(30.dp),
            contentAlignment = Alignment.Center
        ) {
            if (isCurrent) {
                AnimatedEqualizerBars(
                    isPlaying = isPlaying,
                    color = eqColor,
                    modifier = Modifier.size(16.dp)
                )
            } else {
                Text(
                    text = formatTrackNumber(index),
                    style = MonoTimeStyle.copy(fontWeight = FontWeight.Medium),
                    color = rowSubColor
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold
                ),
                color = activeTitleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = subtitleOverride ?: "${track.artist} • ${formatDuration(track.durationMs)}",
                style = MaterialTheme.typography.bodySmall,
                color = rowSubColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (reorderMode) {
            IconButton(onClick = onMoveUp, enabled = canMoveUp) {
                Icon(
                    painter = painterResource(R.drawable.ic_ui_arrow_upward),
                    contentDescription = "Move up",
                    tint = if (canMoveUp) palette.inkPrimary else palette.inkMuted.copy(alpha = 0.3f),
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = onMoveDown, enabled = canMoveDown) {
                Icon(
                    painter = painterResource(R.drawable.ic_ui_arrow_downward),
                    contentDescription = "Move down",
                    tint = if (canMoveDown) palette.inkPrimary else palette.inkMuted.copy(alpha = 0.3f),
                    modifier = Modifier.size(20.dp)
                )
            }
        } else {
            val hasMenu = onToggleFavorite != null || onAddToPlaylist != null || onEnqueueNext != null ||
                onShare != null || onDetails != null || onRemove != null || canMoveUp || canMoveDown
            if (hasMenu) {
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_ui_more_vert),
                            contentDescription = "Track options",
                            tint = palette.inkSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        shape = RoundedCornerShape(18.dp),
                        containerColor = if (palette.isLiquidGlass) Color(0xFF141418).copy(alpha = 0.92f) else palette.sheetSurface,
                        border = if (palette.isLiquidGlass) BorderStroke(1.dp, palette.cardBorderBrush()) else null
                    ) {
                        if (onToggleFavorite != null) {
                            DropdownMenuItem(
                                text = { Text(if (track.isFavorite) "Remove favorite" else "Favorite", color = palette.inkPrimary) },
                                leadingIcon = {
                                    Icon(
                                        painterResource(if (track.isFavorite) R.drawable.ic_ui_favorite else R.drawable.ic_ui_favorite_border),
                                        null,
                                        tint = if (track.isFavorite) palette.primary else palette.inkSecondary
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    onToggleFavorite()
                                }
                            )
                        }
                        if (onAddToPlaylist != null) {
                            DropdownMenuItem(
                                text = { Text("Add to playlist", color = palette.inkPrimary) },
                                leadingIcon = { Icon(painterResource(R.drawable.ic_ui_playlist_add), null, tint = palette.primary) },
                                onClick = {
                                    menuOpen = false
                                    onAddToPlaylist()
                                }
                            )
                        }
                        if (onEnqueueNext != null) {
                            DropdownMenuItem(
                                text = { Text("Play next", color = palette.inkPrimary) },
                                leadingIcon = { Icon(painterResource(R.drawable.ic_ui_queue_music), null, tint = palette.inkSecondary) },
                                onClick = {
                                    menuOpen = false
                                    onEnqueueNext()
                                }
                            )
                        }
                        if (onShare != null) {
                            DropdownMenuItem(
                                text = { Text("Share", color = palette.inkPrimary) },
                                leadingIcon = { Icon(painterResource(R.drawable.ic_ui_share), null, tint = palette.inkSecondary) },
                                onClick = {
                                    menuOpen = false
                                    onShare()
                                }
                            )
                        }
                        if (onDetails != null) {
                            DropdownMenuItem(
                                text = { Text("Track details", color = palette.inkPrimary) },
                                leadingIcon = { Icon(painterResource(R.drawable.ic_ui_info), null, tint = palette.inkSecondary) },
                                onClick = {
                                    menuOpen = false
                                    onDetails()
                                }
                            )
                        }
                        if (onRemove != null) {
                            HorizontalDivider(color = palette.borderSubtle, modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
                            DropdownMenuItem(
                                text = { Text(removeLabel, color = palette.error) },
                                leadingIcon = { Icon(painterResource(R.drawable.ic_ui_remove_circle_outline), null, tint = palette.error) },
                                onClick = {
                                    menuOpen = false
                                    onRemove()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
