package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.Track
import com.example.data.model.formatDuration
import com.example.ui.motion.LocalMotionConfig
import com.example.ui.motion.tempoPressScale
import com.example.ui.theme.CoverPalette
import com.example.ui.theme.LocalTempoPalette
import com.example.ui.theme.MonoTimeStyle
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Expandable bottom drawer sheet for Albums and Artists over the library:
 * - Solid opaque background in EVERY theme (including Glass).
 * - Opens at ~60% height, drags smoothly up to 100% full screen, drags down to close.
 * - Keeps cover, metadata, action icons, Play, Shuffle, and scrollable song list.
 * - Rendered inside the library container so the Mini Player stays usable underneath.
 */
@Composable
fun CollectionDrawerSheet(
    typeLabel: String,
    metaSummary: String,
    title: String,
    subtitle: String,
    coverArtUri: String?,
    coverTrackHash: String? = null,
    coverRevision: Int = 0,
    tracks: List<Track>,
    currentTrackUri: String?,
    isPlaying: Boolean,
    bottomContentPadding: Dp,
    drawerTestTag: String = "collection_drawer",
    onDismiss: () -> Unit,
    onPlayTrack: (List<Track>, Int) -> Unit,
    onShufflePlay: (List<Track>) -> Unit,
    actionIcons: @Composable () -> Unit = {},
    onToggleFavorite: ((Track) -> Unit)? = null,
    onAddToPlaylist: ((Track) -> Unit)? = null,
    onEnqueueNext: ((Track) -> Unit)? = null,
    onShareTrack: ((Track) -> Unit)? = null,
    onTrackDetails: ((Track) -> Unit)? = null
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val sheetFraction = remember { Animatable(0f) }
    var isClosing by remember { mutableStateOf(false) }

    val animDuration = if (motion.systemReduced) 0 else 280
    val defaultPeekFraction = 0.60f

    LaunchedEffect(Unit) {
        if (motion.systemReduced) {
            sheetFraction.snapTo(defaultPeekFraction)
        } else {
            sheetFraction.animateTo(
                targetValue = defaultPeekFraction,
                animationSpec = tween(durationMillis = animDuration, easing = FastOutSlowInEasing)
            )
        }
    }

    val dismissDrawer: () -> Unit = {
        if (!isClosing) {
            isClosing = true
            scope.launch {
                if (motion.systemReduced) {
                    sheetFraction.snapTo(0f)
                } else {
                    sheetFraction.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
                    )
                }
                onDismiss()
            }
        }
    }

    BackHandler(onBack = dismissDrawer)

    val settleFraction: (Float) -> Unit = { velocityY ->
        val current = sheetFraction.value
        val target = when {
            velocityY >= 950f && current <= 0.85f -> 0f
            velocityY >= 1400f -> 0f
            velocityY <= -950f -> 1f
            current >= 0.78f -> 1f
            current < 0.36f -> 0f
            else -> defaultPeekFraction
        }
        if (target <= 0f) {
            dismissDrawer()
        } else {
            scope.launch {
                if (motion.systemReduced) {
                    sheetFraction.snapTo(target)
                } else {
                    sheetFraction.animateTo(
                        targetValue = target,
                        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing)
                    )
                }
            }
        }
    }

    // Solid opaque surface in EVERY theme (including Glass)
    val sheetBg = when {
        palette.isLiquidGlass -> lerp(Color(0xFF14161F), palette.background.copy(alpha = 1f), 0.16f).copy(alpha = 1f)
        palette.isLight -> palette.background.copy(alpha = 1f)
        else -> palette.surface.copy(alpha = 1f)
    }
    val primaryInk = CoverPalette.ensureContrast(palette.inkPrimary, sheetBg, 4.5)
    val secondaryInk = CoverPalette.ensureContrast(palette.inkSecondary, sheetBg, 4.5)

    val playContainer = CoverPalette.ensureContrast(palette.primary, sheetBg, 3.0)
    val playContent = CoverPalette.ensureContrast(
        com.example.ui.theme.contrastingInk(playContainer),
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

    val trackKeys = remember(tracks) {
        val counts = HashMap<String, Int>(tracks.size)
        tracks.map { t ->
            val base = "${t.id}_${t.uri}"
            val occ = counts.getOrDefault(base, 0)
            counts[base] = occ + 1
            if (occ == 0) base else "${base}#$occ"
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val containerHeightPx = remember(maxHeight, density) {
            with(density) { maxHeight.toPx().coerceAtLeast(1f) }
        }
        val currentFraction = sheetFraction.value.coerceIn(0f, 1f)
        val topCornerRadius = (24f * (1f - ((currentFraction - 0.85f) / 0.15f).coerceIn(0f, 1f))).dp
        val scrimAlpha = (0.48f * (currentFraction / defaultPeekFraction).coerceIn(0f, 1f))

        // Dim scrim behind the drawer — tap to dismiss
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = scrimAlpha))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = dismissDrawer
                )
        )

        val nestedScrollConnection = remember(containerHeightPx) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    val deltaY = available.y
                    val f = sheetFraction.value
                    // Pulling UP while not yet full screen expands the drawer first
                    if (deltaY < 0f && f < 0.999f) {
                        val next = (f - deltaY / containerHeightPx).coerceIn(0f, 1f)
                        val consumedY = -(next - f) * containerHeightPx
                        scope.launch { sheetFraction.snapTo(next) }
                        return Offset(0f, consumedY)
                    }
                    // Pulling DOWN when the song list is scrolled to top shrinks/closes the drawer
                    val atListTop = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
                    if (deltaY > 0f && atListTop) {
                        val next = (f - deltaY / containerHeightPx).coerceIn(0f, 1f)
                        val consumedY = -(next - f) * containerHeightPx
                        scope.launch { sheetFraction.snapTo(next) }
                        return Offset(0f, consumedY)
                    }
                    return Offset.Zero
                }

                override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                    val f = sheetFraction.value
                    if (f < 0.995f || available.y > 600f) {
                        settleFraction(available.y)
                        return available
                    }
                    return Velocity.Zero
                }
            }
        }

        val drawerTopOffsetPx = ((1f - currentFraction) * containerHeightPx).roundToInt()

        Surface(
            shape = RoundedCornerShape(topStart = topCornerRadius, topEnd = topCornerRadius),
            color = sheetBg,
            shadowElevation = if (currentFraction < 0.98f) 16.dp else 0.dp,
            border = if (currentFraction < 0.98f) {
                BorderStroke(1.dp, palette.borderSubtle.copy(alpha = 0.6f))
            } else null,
            modifier = Modifier
                .fillMaxSize()
                .offset { IntOffset(0, drawerTopOffsetPx) }
                .nestedScroll(nestedScrollConnection)
                .testTag(drawerTestTag)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (currentFraction > 0.85f) Modifier.statusBarsPadding() else Modifier)
            ) {
                // Draggable grabber & header
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(containerHeightPx) {
                            val tracker = VelocityTracker()
                            detectVerticalDragGestures(
                                onDragStart = { tracker.resetTracking() },
                                onDragEnd = { settleFraction(tracker.calculateVelocity().y) },
                                onDragCancel = { settleFraction(0f) },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    val next = (sheetFraction.value - dragAmount / containerHeightPx).coerceIn(0f, 1f)
                                    scope.launch { sheetFraction.snapTo(next) }
                                }
                            )
                        }
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    // Grabber pill
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .width(40.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(secondaryInk.copy(alpha = 0.36f))
                    )
                    Spacer(Modifier.height(10.dp))

                    // Close / title label row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "$typeLabel • $metaSummary",
                                style = MaterialTheme.typography.labelMedium,
                                color = secondaryInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = {
                                motion.tick(haptics)
                                dismissDrawer()
                            },
                            modifier = Modifier.testTag("${drawerTestTag}_close")
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_ui_close),
                                contentDescription = "Close $typeLabel drawer",
                                tint = primaryInk,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    // Cover + title/subtitle + action icons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(82.dp)
                                .shadow(
                                    elevation = 10.dp,
                                    shape = RoundedCornerShape(16.dp),
                                    ambientColor = Color.Black.copy(alpha = 0.18f),
                                    spotColor = Color.Black.copy(alpha = 0.18f)
                                )
                                .clip(RoundedCornerShape(16.dp))
                                .background(palette.surfaceHigh),
                            contentAlignment = Alignment.Center
                        ) {
                            TempoArtwork(
                                artUri = coverArtUri,
                                trackHash = coverTrackHash,
                                revision = coverRevision,
                                contentDescription = title,
                                cornerRadius = 16.dp,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        Spacer(Modifier.width(14.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = primaryInk,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (subtitle.isNotBlank()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = secondaryInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                actionIcons()
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // Play & Shuffle buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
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
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .tempoPressScale()
                                .testTag("${drawerTestTag}_play")
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_ui_play_circle_outline),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Play",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = shuffleContainer,
                            border = if (palette.isLiquidGlass) BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)) else null,
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .tempoPressScale()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(enabled = tracks.isNotEmpty()) {
                                    motion.tick(haptics)
                                    onShufflePlay(tracks)
                                }
                                .testTag("${drawerTestTag}_shuffle")
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_ui_shuffle),
                                    contentDescription = null,
                                    tint = shuffleContent,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "Shuffle",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = shuffleContent,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = palette.borderSubtle.copy(alpha = 0.45f))

                // Scrollable songs list
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth().navigationBarsPadding(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 6.dp,
                        bottom = bottomContentPadding + 16.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    itemsIndexed(
                        items = tracks,
                        key = { idx, _ -> trackKeys[idx] }
                    ) { idx, track ->
                        val isCurrent = track.uri == currentTrackUri
                        DrawerTrackRow(
                            index = idx,
                            track = track,
                            isCurrent = isCurrent,
                            isPlaying = isPlaying && isCurrent,
                            sheetBg = sheetBg,
                            onClick = { onPlayTrack(tracks, idx) },
                            onToggleFavorite = onToggleFavorite?.let { cb -> { cb(track) } },
                            onAddToPlaylist = onAddToPlaylist?.let { cb -> { cb(track) } },
                            onEnqueueNext = onEnqueueNext?.let { cb -> { cb(track) } },
                            onShare = onShareTrack?.let { cb -> { cb(track) } },
                            onDetails = onTrackDetails?.let { cb -> { cb(track) } }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerTrackRow(
    index: Int,
    track: Track,
    isCurrent: Boolean,
    isPlaying: Boolean,
    sheetBg: Color,
    onClick: () -> Unit,
    onToggleFavorite: (() -> Unit)?,
    onAddToPlaylist: (() -> Unit)?,
    onEnqueueNext: (() -> Unit)?,
    onShare: (() -> Unit)?,
    onDetails: (() -> Unit)?
) {
    val palette = LocalTempoPalette.current
    var menuOpen by remember { mutableStateOf(false) }

    val rowBg = when {
        !isCurrent -> Color.Transparent
        palette.isLight -> palette.primary.copy(alpha = 0.12f)
        else -> palette.primary.copy(alpha = 0.15f)
    }
    val effectiveBg = if (isCurrent) CoverPalette.compositeOver(rowBg, sheetBg) else sheetBg
    val titleColor = CoverPalette.ensureContrast(palette.inkPrimary, effectiveBg, 4.5)
    val subColor = CoverPalette.ensureContrast(palette.inkSecondary, effectiveBg, 4.5)
    val eqColor = CoverPalette.ensureContrast(
        if (palette.isLight) palette.primary else palette.primaryHighlight,
        effectiveBg,
        3.0
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(rowBg)
            .then(
                if (isCurrent) Modifier.border(1.dp, eqColor.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                else Modifier
            )
            .clickable(onClick = onClick)
            .padding(start = if (isCurrent) 4.dp else 8.dp, end = 2.dp, top = 9.dp, bottom = 9.dp)
            .testTag("drawer_track_row_${track.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isCurrent) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(26.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(eqColor)
            )
            Spacer(Modifier.width(5.dp))
        }
        Box(
            modifier = Modifier.width(28.dp),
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
                    text = "${index + 1}",
                    style = MonoTimeStyle.copy(fontWeight = FontWeight.Medium),
                    color = subColor
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold
                ),
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = "${track.artist} • ${formatDuration(track.durationMs)}",
                style = MaterialTheme.typography.bodySmall,
                color = subColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box {
            IconButton(
                onClick = { menuOpen = true },
                modifier = Modifier.testTag("drawer_track_menu_${track.id}")
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_ui_more_vert),
                    contentDescription = "Track options",
                    tint = subColor,
                    modifier = Modifier.size(20.dp)
                )
            }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                containerColor = palette.sheetSurface
            ) {
                onEnqueueNext?.let { cb ->
                    DropdownMenuItem(
                        text = { Text("Play next", color = palette.inkPrimary) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_ui_queue_music), null, tint = palette.inkSecondary, modifier = Modifier.size(18.dp)) },
                        onClick = { menuOpen = false; cb() }
                    )
                }
                onToggleFavorite?.let { cb ->
                    DropdownMenuItem(
                        text = { Text(if (track.isFavorite) "Remove favorite" else "Add to favorites", color = palette.inkPrimary) },
                        leadingIcon = { Icon(painterResource(if (track.isFavorite) R.drawable.ic_ui_favorite else R.drawable.ic_ui_favorite_border), null, tint = palette.inkSecondary, modifier = Modifier.size(18.dp)) },
                        onClick = { menuOpen = false; cb() }
                    )
                }
                onAddToPlaylist?.let { cb ->
                    DropdownMenuItem(
                        text = { Text("Add to playlist", color = palette.inkPrimary) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_ui_playlist_add), null, tint = palette.inkSecondary, modifier = Modifier.size(18.dp)) },
                        onClick = { menuOpen = false; cb() }
                    )
                }
                onShare?.let { cb ->
                    DropdownMenuItem(
                        text = { Text("Share", color = palette.inkPrimary) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_ui_share), null, tint = palette.inkSecondary, modifier = Modifier.size(18.dp)) },
                        onClick = { menuOpen = false; cb() }
                    )
                }
                onDetails?.let { cb ->
                    DropdownMenuItem(
                        text = { Text("Details", color = palette.inkPrimary) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_ui_info), null, tint = palette.inkSecondary, modifier = Modifier.size(18.dp)) },
                        onClick = { menuOpen = false; cb() }
                    )
                }
            }
        }
    }
}
